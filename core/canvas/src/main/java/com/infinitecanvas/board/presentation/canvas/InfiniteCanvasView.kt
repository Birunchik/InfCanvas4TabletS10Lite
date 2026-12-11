package com.infinitecanvas.board.presentation.canvas

import android.annotation.SuppressLint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.gestures.canvasGestures
import com.infinitecanvas.board.presentation.canvas.gestures.rememberCanvasGestureHandler
import com.infinitecanvas.board.presentation.canvas.renderer.drawActiveStroke
import com.infinitecanvas.board.presentation.canvas.renderer.drawBaseStrokes
import com.infinitecanvas.board.presentation.canvas.renderer.drawBatchedWorldGrid
import com.infinitecanvas.board.presentation.canvas.renderer.drawDraggedSelection
import com.infinitecanvas.board.presentation.canvas.renderer.drawLassoPreview
import com.infinitecanvas.board.presentation.canvas.renderer.drawPinnedImages
import com.infinitecanvas.board.presentation.canvas.renderer.drawScreenOverlays
import com.infinitecanvas.board.presentation.canvas.renderer.drawStrokeLayers
import com.infinitecanvas.board.presentation.canvas.renderer.drawUnpinnedImages
import com.infinitecanvas.board.presentation.canvas.renderer.drawViewportRasterWithStrips
import com.infinitecanvas.board.presentation.canvas.renderer.rememberCanvasRenderState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Окно «тишины» после последнего onTransform, по истечении которого жест считается
// завершённым и растровый кэш может пересобраться. Кадры жеста приходят каждые ~8–16 мс,
// поэтому 80 мс достаточно, чтобы не сработать посреди зума.
private const val GESTURE_END_DEBOUNCE_MS = 80L

// Дебаунс предварительной сборки растров драга выделения: не пересобираем их на каждый
// кадр панорамирования/стирания, но успеваем до того, как пользователь нажмёт на выделение.
private const val PREWARM_DEBOUNCE_MS = 150L

// Как часто писать контекст сцены в logcat во время жеста (для замеров).
private const val SCENE_LOG_INTERVAL_MS = 500L

// Экранный растр работает и на большом зуме: штрихов там мало, но они огромные,
// и векторная тесселяция всё равно стоит десятки мс (замер B: 3.16×, p90 render 31 мс).
// Выше этого порога — уже крайний случай, оставляем вектор.
private const val SCREEN_RASTER_MAX_SCALE = 8.0

// Холдер Job'а дебаунса: значение не участвует в композиции, поэтому обычный класс,
// а не mutableStateOf (иначе Compose зря подписывался бы на него).
private class TransformEndJob {
    var job: Job? = null
}

/**
 * Весь холст — один Canvas: слои рисуются вручную в фиксированном порядке,
 * чтобы на кадр приходился один draw-проход и одна композиция, а не семь слоёв.
 */
@Composable
fun InfiniteCanvasView(
    quadtree: Quadtree,
    boardId: Long,
    viewportState: ViewportState,
    images: List<BoardImage>,
    selectedImageId: Long?,
    imageCache: BoardImageCache,
    imageLoadTick: Int = 0,
    contentTick: Int = 0,
    allStrokes: List<Stroke> = emptyList(),
    activeTool: CanvasTool,
    activeBrush: Brush,
    selectedStrokeIds: Set<Long>,
    selectionBounds: WorldBounds?,
    isZoomLocked: Boolean = false,
    allowFingerDrawing: Boolean = false,
    cropMode: Boolean = false,
    cropImageId: Long? = null,
    cropInnerRect: CropRect = CropRect.FULL,
    airSelectDeleteEnabled: Boolean = true,
    onCanvasViewportSizeChanged: (widthPx: Int, heightPx: Int) -> Unit,
    /**
     * Источник id для коммитимого штриха — обязателен намеренно.
     *
     * Порядок наложения штрихов держится на `id` (сортировка в draw-фазе), поэтому
     * значения обязаны быть уникальными и монотонными. Дефолт с `System.nanoTime()`
     * давал бы вызывающему молчаливо неверный контракт; в приложении сюда приходит
     * генератор доски (`BoardViewModel.nextStrokeId`).
     */
    nextStrokeId: () -> Long,
    onStrokeCommitted: (Stroke) -> Unit,
    onEraseStrokes: (Set<Long>) -> Unit,
    onStrokesSelected: (Set<Long>) -> Unit,
    onLassoSelectionCommitted: (Set<Long>) -> Unit,
    onMoveSelectedStrokes: (dx: Double, dy: Double) -> Unit,
    onImageSelected: (Long?) -> Unit,
    onUpdateImageBounds: (imageId: Long, newBounds: WorldBounds) -> Unit,
    onCropRectChanged: (CropRect) -> Unit,
    onEraseSessionBegin: () -> Unit,
    onEraseSessionEnd: () -> Unit,
    onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    backgroundColor: Color = Color(0xFFF8F9FA),
    gridColor: Color = Color(0xFFE0E3E7)
) {
    val renderState = rememberCanvasRenderState()
    val interactionState = rememberCanvasInteractionState()
    val rasterScope = rememberCoroutineScope()
    val rasterCache = remember { BoardRasterCache(rasterScope) }
    // Фон драга выделения: один растр «все видимые штрихи, кроме выделенных» на жест.
    val dragBackground = remember { SelectionDragBackground(rasterScope) }
    // «Грациозное отпускание»: снимок последнего кадра драга, который показывается, пока
    // после коммита перемещения не готов новый LOD-растр. Иначе в растровом режиме
    // на отпускании проскакивает векторный кадр: adaptiveMinScreenSizePx отбрасывает
    // суб-пиксельные штрихи, и они «мелькают» относительно растра.
    val releaseGrace = remember { ReleaseGrace() }
    // Экранный растр для больших досок/зума 0.55–0.95, где мировой LOD уже не влезает:
    // видимая область + запас 1:1, вскрывшиеся полосы добиваются вектором.
    val screenRasterCache = remember { ViewportRasterCache(rasterScope) }

    // Размер холста нужен префетчу растров — держим его в state, а не только в draw-фазе.
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Предварительная сборка растров драга.
    //
    // Собираем их, как только выделение появилось (с дебаунсом), а не в момент нажатия:
    // иначе первые кадры жеста рисуются запасным векторным путём, и вход в драг читается
    // как «мигание» резкости. Пока выделения нет — кэш (и ~11–25 МБ битмапов) освобождаем.
    LaunchedEffect(
        selectedStrokeIds,
        allStrokes,
        viewportState,
        canvasSize,
        interactionState.selectionDragActive
    ) {
        if (selectedStrokeIds.isEmpty() || canvasSize.width <= 0 || canvasSize.height <= 0) {
            dragBackground.clear()
            releaseGrace.clear()
            return@LaunchedEffect
        }
        // Пока идёт пан/зум с выделением, запрос откладываем (иначе на каждый кадр
        // собирался бы новый полноэкранный фон). На старте драга — собираем сразу.
        if (!interactionState.selectionDragActive) {
            delay(PREWARM_DEBOUNCE_MS)
        }
        dragBackground.request(
            allStrokes = allStrokes,
            selectedIds = selectedStrokeIds,
            viewport = viewportState,
            widthPx = canvasSize.width,
            heightPx = canvasSize.height
        )
    }

    // «Идёт жест зума/пана»: true, пока приходят onTransform; сбрасывается после
    // GESTURE_END_DEBOUNCE_MS тихих кадров (жест отпущен). Пока true, растровый кэш
    // не пересобирается — иначе сборка тысяч Path выполнялась бы на каждый кадр зума.
    var isViewportTransforming by remember { mutableStateOf(false) }
    val transformEndJob = remember { TransformEndJob() }
    val currentOnTransform by rememberUpdatedState(onTransform)
    val onTransformDebounced: (Float, Float, Float, Float, Float) -> Unit = remember {
        { panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float ->
            isViewportTransforming = true
            transformEndJob.job?.cancel()
            transformEndJob.job = rasterScope.launch {
                delay(GESTURE_END_DEBOUNCE_MS)
                isViewportTransforming = false
            }
            currentOnTransform(panX, panY, zoom, centroidX, centroidY)
        }
    }

    // Запрос LOD-растра — только из эффекта. Draw-фаза теперь не стартует генерацию:
    // она лишь читает готовый растр (`cachedFor`), поэтому её поведение не зависит
    // от того, сколько раз Compose её вызвал.
    LaunchedEffect(allStrokes, viewportState.scale, isViewportTransforming) {
        // Растр включается по политике качества/стоимости (BoardRasterCache.canRasterize),
        // а не по жёсткому порогу масштаба: на промежуточном зуме вектор уже дорог.
        if (!rasterCache.canRasterize(allStrokes, viewportState.scale)) return@LaunchedEffect
        if (isViewportTransforming) return@LaunchedEffect
        rasterCache.request(allStrokes, viewportState.scale)
    }

    // Экранный растр — только из эффекта. Пан внутри запаса не пересобирает растр;
    // при выходе за запас запрос запускается, а вскрывшиеся полосы на кадре рисуются
    // вектором (см. drawViewportRasterWithStrips). Во время зума старый растр
    // масштабируется, пересборка — после остановки.
    LaunchedEffect(
        allStrokes,
        viewportState,
        canvasSize,
        isViewportTransforming,
        interactionState.selectionDragActive
    ) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || allStrokes.isEmpty()) {
            screenRasterCache.clear()
            return@LaunchedEffect
        }
        val worldRasterEnabled = rasterCache.canRasterize(allStrokes, viewportState.scale)
        val screenRasterEnabled = !worldRasterEnabled &&
            viewportState.scale < SCREEN_RASTER_MAX_SCALE &&
            !interactionState.selectionDragActive
        if (!screenRasterEnabled) {
            screenRasterCache.clear()
            return@LaunchedEffect
        }
        // Освобождаем мировой LOD, пока он не используется (иначе висят оба растра).
        rasterCache.clear()
        if (isViewportTransforming) {
            // Первый вход в экранный режим во время pinch: нужен хотя бы один растр,
            // иначе весь жест идёт вектором. Собираем один раз, не на каждый кадр.
            if (screenRasterCache.hasPendingWork()) return@LaunchedEffect
            if (screenRasterCache.cachedFor(allStrokes) == null) {
                screenRasterCache.request(
                    strokes = allStrokes,
                    viewport = viewportState,
                    widthPx = canvasSize.width,
                    heightPx = canvasSize.height
                )
            }
            return@LaunchedEffect
        }
        screenRasterCache.request(
            strokes = allStrokes,
            viewport = viewportState,
            widthPx = canvasSize.width,
            heightPx = canvasSize.height
        )
    }

    // Инвалидация «грациозного отпускания» — тоже эффект: draw-фаза не имеет права
    // менять состояние (иначе сброс зависел бы от числа вызовов draw).
    LaunchedEffect(
        releaseGrace.version,
        rasterCache.version,
        screenRasterCache.version,
        allStrokes,
        selectedStrokeIds,
        viewportState,
        canvasSize,
        interactionState.selectionDragActive
    ) {
        if (!releaseGrace.hasContent) return@LaunchedEffect
        if (interactionState.selectionDragActive) {
            releaseGrace.clear()
            return@LaunchedEffect
        }
        val worldRasterEnabled = rasterCache.canRasterize(allStrokes, viewportState.scale)
        val screenRasterEnabled = !worldRasterEnabled &&
            viewportState.scale < SCREEN_RASTER_MAX_SCALE
        if (!worldRasterEnabled && !screenRasterEnabled) {
            // В векторном режиме снимок не применяется.
            releaseGrace.clear()
            return@LaunchedEffect
        }
        val freshRaster = if (worldRasterEnabled) {
            rasterCache.cachedFor(allStrokes) != null
        } else {
            screenRasterCache.cachedFor(allStrokes) != null
        }
        if (freshRaster) {
            // Готов новый растр: он уже содержит перемещённое выделение, снимок не нужен.
            releaseGrace.clear()
            return@LaunchedEffect
        }
        // `usable` сам сбросит снимок, если разошёлся вьюпорт/размер/выделение/список
        // штрихов, и «усыновит» новый список в первом подходящем кадре.
        releaseGrace.usable(
            allStrokes = allStrokes,
            selectedIds = selectedStrokeIds,
            viewport = viewportState,
            widthPx = canvasSize.width,
            heightPx = canvasSize.height
        )
    }

    // Контекст сцены для замеров: без него нельзя понять, к какому масштабу/набору
    // относятся цифры gfxinfo. Логирование включается системным свойством:
    // `adb shell setprop log.tag.InfCanvasPerf DEBUG` (см. build/profiling/measure.ps1).
    val currentViewport by rememberUpdatedState(viewportState)
    val currentStrokes by rememberUpdatedState(allStrokes)
    val currentSelection by rememberUpdatedState(selectedStrokeIds)
    val currentCanvasSize by rememberUpdatedState(canvasSize)
    val sceneVisibleBuffer = remember { ArrayList<Stroke>(128) }
    val selectionDraggingForLog =
        interactionState.selectionDragActive && selectedStrokeIds.isNotEmpty()
    LaunchedEffect(isViewportTransforming, selectionDraggingForLog) {
        if (!isScenePerfEnabled()) return@LaunchedEffect
        if (!isViewportTransforming && !selectionDraggingForLog) return@LaunchedEffect
        while (isActive) {
            val viewport = currentViewport
            val strokes = currentStrokes
            val selected = currentSelection
            val size = currentCanvasSize
            val scale = viewport.scale
            val rasterAllowed = rasterCache.canRasterize(strokes, scale)
            val lod = if (rasterAllowed) {
                rasterCache.cachedFor(strokes)
            } else {
                null
            }
            val screenRasterAllowed = !rasterAllowed && scale < SCREEN_RASTER_MAX_SCALE
            val screenRaster = if (screenRasterAllowed) {
                screenRasterCache.cachedFor(strokes)
            } else {
                null
            }
            val dragRasterReady = selectionDraggingForLog && dragBackground.cachedFor(
                allStrokes = strokes,
                selectedIds = selected,
                viewport = viewport,
                widthPx = size.width,
                heightPx = size.height
            ) != null
            val graceActive = releaseGrace.isUsable(
                allStrokes = strokes,
                selectedIds = selected,
                viewport = viewport,
                widthPx = size.width,
                heightPx = size.height
            )
            logScenePerf(
                formatScenePerfLine(
                    scale = scale,
                    visibleStrokes = countVisibleStrokes(
                        quadtree = quadtree,
                        viewport = viewport,
                        widthPx = size.width,
                        heightPx = size.height,
                        buffer = sceneVisibleBuffer
                    ),
                    selectedStrokes = selected.size,
                    dragging = selectionDraggingForLog,
                    rasterAllowed = rasterAllowed,
                    screenRasterAllowed = screenRasterAllowed,
                    lodWidthPx = lod?.image?.width,
                    screenWidthPx = screenRaster?.image?.width,
                    dragRasterReady = dragRasterReady,
                    graceActive = graceActive
                )
            )
            delay(SCENE_LOG_INTERVAL_MS)
        }
    }

    val gestureHandler = rememberCanvasGestureHandler(
        viewportState = viewportState,
        activeTool = activeTool,
        activeBrush = activeBrush,
        selectedStrokeIds = selectedStrokeIds,
        selectionBounds = selectionBounds,
        images = images,
        selectedImageId = selectedImageId,
        quadtree = quadtree,
        isZoomLocked = isZoomLocked,
        allowFingerDrawing = allowFingerDrawing,
        cropMode = cropMode,
        cropImageId = cropImageId,
        cropInnerRect = cropInnerRect,
        airSelectDeleteEnabled = airSelectDeleteEnabled,
        renderState = renderState,
        interactionState = interactionState,
        nextStrokeId = nextStrokeId,
        onStrokeCommitted = onStrokeCommitted,
        onEraseStrokes = onEraseStrokes,
        onStrokesSelected = onStrokesSelected,
        onLassoSelectionCommitted = onLassoSelectionCommitted,
        onMoveSelectedStrokes = onMoveSelectedStrokes,
        // Снимок «грациозного отпускания» — на момент коммита, пока кэш фона валиден.
        onSelectionDragCommitted = { dx, dy ->
            releaseGrace.capture(
                backdrop = dragBackground.peekCached(),
                dx = dx,
                dy = dy,
                viewport = viewportState,
                widthPx = canvasSize.width,
                heightPx = canvasSize.height,
                selectedIds = selectedStrokeIds
            )
        },
        onImageSelected = onImageSelected,
        onUpdateImageBounds = onUpdateImageBounds,
        onCropRectChanged = onCropRectChanged,
        onEraseSessionBegin = onEraseSessionBegin,
        onEraseSessionEnd = onEraseSessionEnd,
        onTransform = onTransformDebounced
    )

    // Нижняя граница масштаба: при scale → 0 ширина лассо (2.5f / scale) улетела бы в бесконечность.
    val currentScaleFloat = viewportState.scale.toFloat().coerceAtLeast(0.1f)

    // Холст собран из ДВУХ слоёв вместо одного Canvas.
    //
    // Замер (SM-X400, 60 Гц): после P0 кадр драга выделения стоил draw 7.8 + render 10.0 +
    // gpu 10.6 мс — сцена (сетка, фото, фон) перерисовывалась целиком, хотя менялось только
    // положение выделения. Статический слой лежит в собственном graphicsLayer: HWUI держит
    // его текстуру, пока обновляется только динамический слой. Сцена перерисовывается лишь
    // при смене самой сцены (вьюпорт, контент, картинки, готовность растра, старт/конец драга).
    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                canvasSize = IntSize(size.width, size.height)
                onCanvasViewportSizeChanged(size.width, size.height)
            }
            .background(backgroundColor)
            .canvasGestures(gestureHandler, renderState.pathCache)
    ) {
        // ── Слой 1: статическая сцена ────────────────────────────────────────────────
        Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
            // Только «сценовые» тики. activeTick здесь НЕ читаем: он меняется на каждое
            // движение пальца, и сцена перерисовывалась бы впустую.
            @Suppress("UNUSED_EXPRESSION")
            imageLoadTick
            @Suppress("UNUSED_EXPRESSION")
            contentTick
            @Suppress("UNUSED_EXPRESSION")
            rasterCache.version
            @Suppress("UNUSED_EXPRESSION")
            screenRasterCache.version
            @Suppress("UNUSED_EXPRESSION")
            dragBackground.version
            // Снимок «грациозного отпускания»: сцена перерисовывается, когда он включился
            // (коммит перемещения) или сбросился (готов новый LOD-растр).
            @Suppress("UNUSED_EXPRESSION")
            releaseGrace.version
            // Старт/конец драга выделения — два события на жест, не каждое движение.
            @Suppress("UNUSED_EXPRESSION")
            interactionState.selectionDragActive

            val canvasWidth = size.width
            val canvasHeight = size.height

            val worldLeft = viewportState.screenToWorldX(0f)
            val worldTop = viewportState.screenToWorldY(0f)
            val worldRight = viewportState.screenToWorldX(canvasWidth)
            val worldBottom = viewportState.screenToWorldY(canvasHeight)

            // 1. Сетка мира
            drawBatchedWorldGrid(
                viewportState = viewportState,
                worldLeft = worldLeft,
                worldTop = worldTop,
                worldRight = worldRight,
                worldBottom = worldBottom,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                gridColor = gridColor,
                gridPath = renderState.gridPath
            )

            val hasSelection = selectedStrokeIds.isNotEmpty()
            val selectionDragging = interactionState.selectionDragActive && hasSelection

            val queryBounds = WorldBounds(
                minX = worldLeft,
                minY = worldTop,
                maxX = worldRight,
                maxY = worldBottom
            )
            quadtree.query(queryBounds, renderState.visibleStrokesBuffer)
            // Порядок наложения обязан быть стабильным между кадрами, а query обходит узлы
            // дерева (порядок зависит от раскладки, а не от времени рисования).
            // Сортируем здесь, но только когда состав набора изменился: sortBy на каждом
            // кадре — это аллокация списка + O(n log n) в draw-фазе, т.е. ровно то,
            // от чего защищает инвариант «не аллоцировать».
            renderState.sortVisibleStrokesIfChanged()

            // Фон драга выделения: «все видимые штрихи, кроме выделенных» + растр самого
            // выделения. Собираются в фоне и кэшируются по (штрихи, выделение, вьюпорт, размер).
            //
            // Draw-фаза только ЧИТАЕТ кэш: запрос запускает LaunchedEffect выше (сразу при
            // старте драга, с дебаунсом в покое). Так поведение кадра не зависит от числа
            // вызовов draw, а генерация никогда не стартует из отрисовки.
            val dragScene = if (selectionDragging) {
                dragBackground.cachedFor(
                    allStrokes = allStrokes,
                    selectedIds = selectedStrokeIds,
                    viewport = viewportState,
                    widthPx = canvasWidth.roundToInt(),
                    heightPx = canvasHeight.roundToInt()
                )
            } else {
                // Сцену без выделения рисуем только в самом жесте: вне его выделение должно
                // быть видно на своём месте (обычная отрисовка ниже).
                null
            }

            // translate + scale с pivot = Offset.Zero повторяет ViewportState.worldToScreen*:
            // менять формулы здесь нельзя, иначе штрихи разъедутся с сеткой, нарисованной в screen-space.
            withTransform({
                translate(
                    left = viewportState.offsetX.toFloat(),
                    top = viewportState.offsetY.toFloat()
                )
                scale(
                    scaleX = viewportState.scale.toFloat(),
                    scaleY = viewportState.scale.toFloat(),
                    pivot = Offset.Zero
                )
            }) {
                // 2. Незакреплённые фотографии (под штрихами)
                drawUnpinnedImages(
                    images = images,
                    boardId = boardId,
                    imageCache = imageCache,
                    gestureHandler = gestureHandler,
                    worldLeft = worldLeft,
                    worldTop = worldTop,
                    worldRight = worldRight,
                    worldBottom = worldBottom
                )
            }

            // 3. Штрихи: если canRasterize разрешает растр — один drawImage,
            // иначе — вектор. При драге выделения выделенные штрихи сюда не попадают:
            // их рисует динамический слой со сдвигом.
            if (dragScene != null) {
                // Фон драга — в SCREEN-space (вне world-трансформа!): растр уже собран
                // тем же world→screen преобразованием, поэтому 1:1 без ресемплинга.
                // FilterQuality.None: масштаб 1:1, билинейная выборка тут только тратит
                // заполнение (на этом GPU — заметные миллисекунды на кадр).
                drawImage(
                    image = dragScene.image,
                    srcOffset = IntOffset(0, 0),
                    srcSize = IntSize(dragScene.image.width, dragScene.image.height),
                    dstOffset = IntOffset(0, 0),
                    dstSize = IntSize(
                        canvasWidth.roundToInt().coerceAtLeast(1),
                        canvasHeight.roundToInt().coerceAtLeast(1)
                    ),
                    filterQuality = FilterQuality.None
                )
            } else {
                // Политика «вектор или растр» — по влезанию контента в растр разумного
                // разрешения, а не по порогу scale. См. BoardRasterCache.canRasterize.
                val worldRasterEnabled = !selectionDragging &&
                    rasterCache.canRasterize(allStrokes, viewportState.scale)
                val screenRasterEnabled = !selectionDragging &&
                    !worldRasterEnabled &&
                    viewportState.scale < SCREEN_RASTER_MAX_SCALE
                val lodRaster = if (worldRasterEnabled) {
                    // Только чтение: пересборку запускает LaunchedEffect. Пока идёт жест,
                    // отдаётся текущий (возможно, менее чёткий) растр — он масштабируется GPU.
                    rasterCache.cachedFor(allStrokes)
                } else {
                    null
                }
                val screenRaster = if (screenRasterEnabled &&
                    screenRasterCache.isUsableAtScale(viewportState.scale)
                ) {
                    screenRasterCache.cachedFor(allStrokes)
                } else {
                    null
                }
                if (lodRaster != null) {
                    // LOD рисуем в SCREEN-space с целыми координатами. Внутри world-трансформа
                    // смещение растра приходилось на дробные экранные пиксели, и Skia
                    // семплировала весь битмап билинейно — сцена после отпускания жеста
                    // выглядела мыльнее, чем та же сцена в 1:1 во время жеста («мигание»
                    // резкости на отпускании).
                    drawLodInScreenSpace(lodRaster, viewportState)
                } else if (screenRaster != null) {
                    // Видимая область + запас уже в пикселях экрана; вскрывшиеся после
                    // пана полосы добиваются вектором — кадр не пустеет.
                    drawViewportRasterWithStrips(
                        raster = screenRaster,
                        viewport = viewportState,
                        canvasWidth = canvasWidth,
                        canvasHeight = canvasHeight,
                        visibleStrokes = renderState.visibleStrokesBuffer,
                        pathCache = renderState.pathCache,
                        scale = viewportState.scale.toFloat()
                    )
                } else if ((worldRasterEnabled || screenRasterEnabled) &&
                    releaseGrace.isUsable(
                        allStrokes = allStrokes,
                        selectedIds = selectedStrokeIds,
                        viewport = viewportState,
                        widthPx = canvasWidth.roundToInt(),
                        heightPx = canvasHeight.roundToInt()
                    )
                ) {
                    // Между коммитом перемещения и новой сборкой LOD-растра. В отдалении
                    // векторный путь отбрасывает суб-пиксельные штрихи (adaptiveMinScreenSizePx),
                    // и они «мелькают» относительно растра, который их показывал. Снимок
                    // последнего кадра драга содержит ровно целевое изображение (фон без
                    // выделения инвариантен, выделение сдвинуто на коммитнутый вектор),
                    // поэтому вместо вектора показываем его — тот же 1:1, без ресемплинга.
                    releaseGrace.sceneImage?.let { image ->
                        drawImage(
                            image = image,
                            srcOffset = IntOffset(0, 0),
                            srcSize = IntSize(image.width, image.height),
                            dstOffset = IntOffset(0, 0),
                            dstSize = IntSize(
                                canvasWidth.roundToInt().coerceAtLeast(1),
                                canvasHeight.roundToInt().coerceAtLeast(1)
                            ),
                            filterQuality = FilterQuality.None
                        )
                    }
                } else {
                    withTransform({
                        translate(
                            left = viewportState.offsetX.toFloat(),
                            top = viewportState.offsetY.toFloat()
                        )
                        scale(
                            scaleX = viewportState.scale.toFloat(),
                            scaleY = viewportState.scale.toFloat(),
                            pivot = Offset.Zero
                        )
                    }) {
                        if (selectionDragging) {
                            drawBaseStrokes(
                                visibleStrokes = renderState.visibleStrokesBuffer,
                                selectedStrokeIds = selectedStrokeIds,
                                pathCache = renderState.pathCache,
                                scale = viewportState.scale.toFloat()
                            )
                        } else {
                            drawStrokeLayers(
                                visibleStrokes = renderState.visibleStrokesBuffer,
                                pathCache = renderState.pathCache,
                                scale = viewportState.scale.toFloat()
                            )
                        }
                    }
                }
            }
        }

        // ── Слой 2: то, что меняется на кадр жеста ───────────────────────────────────
        Canvas(modifier = Modifier.fillMaxSize()) {
            // activeTick: перерисовка при мутации gesture handler (рисование, лассо, ластик).
            @Suppress("UNUSED_EXPRESSION")
            renderState.activeTick
            @Suppress("UNUSED_EXPRESSION")
            interactionState.selectionDragActive
            @Suppress("UNUSED_EXPRESSION")
            dragBackground.version

            val hasSelection = selectedStrokeIds.isNotEmpty()
            val selectionDragging = interactionState.selectionDragActive && hasSelection
            val dragDx = gestureHandler.selectionDragDx
            val dragDy = gestureHandler.selectionDragDy

            // Тот же кэш, что читает статический слой (и который прогревается ещё до
            // нажатия): внутри жеста это попадание в кэш — только сравнение ключа.
            // Запрос генерации здесь не делается: его запускает LaunchedEffect.
            val selectionRaster = if (selectionDragging) {
                dragBackground.cachedFor(
                    allStrokes = allStrokes,
                    selectedIds = selectedStrokeIds,
                    viewport = viewportState,
                    widthPx = size.width.roundToInt(),
                    heightPx = size.height.roundToInt()
                )?.selection
            } else {
                null
            }

            // «Грациозное отпускание»: слой обязан перерисоваться, когда снимок включился
            // или сбросился (готов новый LOD-растр), иначе выделение осталось бы нарисованным
            // поверх LOD-растра, который его уже содержит.
            @Suppress("UNUSED_EXPRESSION")
            releaseGrace.version
            val graceSelection = if (!selectionDragging &&
                (rasterCache.canRasterize(allStrokes, viewportState.scale) ||
                    viewportState.scale < SCREEN_RASTER_MAX_SCALE) &&
                releaseGrace.isUsable(
                    allStrokes = allStrokes,
                    selectedIds = selectedStrokeIds,
                    viewport = viewportState,
                    widthPx = size.width.roundToInt(),
                    heightPx = size.height.roundToInt()
                )
            ) {
                releaseGrace.selection
            } else {
                null
            }

            if (selectionDragging && selectionRaster != null) {
                // Растр выделения уже в пикселях экрана: сдвигаем его на смещение драга
                // (translate во float — без скачков на пол-пикселя) и рисуем 1:1.
                withTransform({
                    translate(
                        (dragDx * viewportState.scale).toFloat(),
                        (dragDy * viewportState.scale).toFloat()
                    )
                }) {
                    drawImage(
                        image = selectionRaster.image,
                        srcOffset = IntOffset(0, 0),
                        srcSize = IntSize(selectionRaster.image.width, selectionRaster.image.height),
                        dstOffset = IntOffset(selectionRaster.left, selectionRaster.top),
                        dstSize = IntSize(selectionRaster.image.width, selectionRaster.image.height),
                        filterQuality = FilterQuality.None
                    )
                }
            } else if (graceSelection != null) {
                // Пока новый LOD-растр не готов, выделение берём из снимка последнего кадра
                // драга: сдвиг на коммитнутый вектор в экранных пикселях (масштаб в снимке
                // тот же — иначе usable() вернул бы false).
                withTransform({
                    translate(releaseGrace.dragShiftScreenX, releaseGrace.dragShiftScreenY)
                }) {
                    drawImage(
                        image = graceSelection.image,
                        srcOffset = IntOffset(0, 0),
                        srcSize = IntSize(graceSelection.image.width, graceSelection.image.height),
                        dstOffset = IntOffset(graceSelection.left, graceSelection.top),
                        dstSize = IntSize(graceSelection.image.width, graceSelection.image.height),
                        filterQuality = FilterQuality.None
                    )
                }
            }

            withTransform({
                translate(
                    left = viewportState.offsetX.toFloat(),
                    top = viewportState.offsetY.toFloat()
                )
                scale(
                    scaleX = viewportState.scale.toFloat(),
                    scaleY = viewportState.scale.toFloat(),
                    pivot = Offset.Zero
                )
            }) {
                val canvasWidth = size.width
                val canvasHeight = size.height

                // 4. Выделенные штрихи со сдвигом драга — поверх сцены, где их нет.
                // Запасной путь: выделение не влезло в растр (слишком большое) — рисуем
                // его вектором, как раньше.
                if (selectionDragging && selectionRaster == null) {
                    // Запрос расширен на величину драга: bounds выделенных в модели и
                    // quadtree ещё старые, и у края экрана они выпали бы из набора.
                    val queryBounds = WorldBounds(
                        minX = viewportState.screenToWorldX(0f) - abs(dragDx),
                        minY = viewportState.screenToWorldY(0f) - abs(dragDy),
                        maxX = viewportState.screenToWorldX(canvasWidth) + abs(dragDx),
                        maxY = viewportState.screenToWorldY(canvasHeight) + abs(dragDy)
                    )
                    quadtree.query(queryBounds, renderState.dragQueryBuffer)
                    drawDraggedSelection(
                        visibleStrokes = renderState.dragQueryBuffer,
                        selectedStrokeIds = selectedStrokeIds,
                        selectionDragDx = dragDx,
                        selectionDragDy = dragDy,
                        pathCache = renderState.pathCache,
                        draggedStrokesBuffer = renderState.draggedStrokesBuffer
                    )
                }

                // 5. Активный (рисуемый сейчас) штрих
                // До коммита его нет в quadtree, поэтому он не попадает в видимый набор
                // и рисуется отдельным проходом поверх закоммиченных.
                drawActiveStroke(
                    activePointCount = gestureHandler.activePoints.size,
                    createStroke = {
                        Stroke.create(
                            id = 0L,
                            points = gestureHandler.activePoints,
                            brush = activeBrush
                        )
                    },
                    activePath = renderState.activePath,
                    cache = renderState.activeStrokeCache
                )

                // 6. Контур лассо
                if (gestureHandler.lassoPoints.size > 1) {
                    drawLassoPreview(
                        lassoWorldPath = gestureHandler.lassoWorldPath,
                        currentScaleFloat = currentScaleFloat,
                        worldDashEffect = renderState.worldDashEffect(currentScaleFloat)
                    )
                }
            }

            // 7. Закреплённые фотографии — экранный слой (не масштабируются с холстом).
            // Здесь, а не в статическом слое: они обязаны лежать поверх рисуемого штриха
            // и выделения (порядок слоёв сохраняем), но под оверлеями.
            drawPinnedImages(
                images = images,
                boardId = boardId,
                imageCache = imageCache,
                gestureHandler = gestureHandler,
                selectedImageId = selectedImageId
            )

            // 8. Экранные оверлеи: HUD фото, HUD лассо, курсор ластика, crop-рамка
            drawScreenOverlays(
                viewportState = viewportState,
                gestureHandler = gestureHandler,
                selectedImageId = selectedImageId,
                images = images,
                selectionBounds = selectionBounds,
                selectedStrokeIds = selectedStrokeIds,
                cropMode = cropMode,
                cropImageId = cropImageId,
                cropInnerRect = cropInnerRect,
                screenDashEffect = renderState.screenDashEffect,
                imageHandleCorners = renderState.imageHandleCorners
            )
        }
    }
}
/**
 * Рисует LOD-растр доски в экранных координатах с целым смещением.
 *
 * Почему не внутри world-трансформа: там смещение растра приходится на дробные экранные
 * пиксели, и Skia выполняет билинейную выборку всего битмапа — сцена выглядит мыльнее,
 * чем тот же контент, нарисованный в 1:1 (например, растр жеста выделения). Плюс растр
 * собирается ровно под текущий масштаб (neededRasterDim), поэтому здесь получается
 * отображение «пиксель в пиксель».
 */
private fun DrawScope.drawLodInScreenSpace(raster: RasterLod, viewport: ViewportState) {
    val scale = viewport.scale
    val left = (raster.bounds.minX * scale + viewport.offsetX).roundToInt()
    val top = (raster.bounds.minY * scale + viewport.offsetY).roundToInt()
    val right = (raster.bounds.maxX * scale + viewport.offsetX).roundToInt()
    val bottom = (raster.bounds.maxY * scale + viewport.offsetY).roundToInt()
    drawImage(
        image = raster.image,
        srcOffset = IntOffset(0, 0),
        srcSize = IntSize(raster.image.width, raster.image.height),
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(
            (right - left).coerceAtLeast(1),
            (bottom - top).coerceAtLeast(1)
        )
    )
}
