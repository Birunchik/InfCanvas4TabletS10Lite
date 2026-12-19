package com.infinitecanvas.board.presentation.canvas

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Окно «тишины» после последнего onTransform, по истечении которого жест считается
// завершённым и растровый кэш может пересобраться. Кадры жеста приходят каждые ~8–16 мс,
// поэтому 80 мс достаточно, чтобы не сработать посреди зума.
private const val GESTURE_END_DEBOUNCE_MS = 80L
private const val RASTER_IDLE_MS = 5_000L

// Дебаунс предварительной сборки растров драга выделения: не пересобираем их на каждый
// кадр панорамирования/стирания, но успеваем до того, как пользователь нажмёт на выделение.
private const val PREWARM_DEBOUNCE_MS = 150L

// Как часто писать контекст сцены в logcat во время жеста (для замеров).
private const val SCENE_LOG_INTERVAL_MS = 500L


// Один таймер на жест. Движение пальцев лишь сдвигает срок завершения.
private class TransformDeadline {
    var uptimeMs = 0L
}

@Composable
internal fun rememberCanvasTransform(
    boardId: Long,
    images: List<BoardImage>,
    imageCache: BoardImageCache,
    quadtree: Quadtree,
    viewportState: ViewportState,
    contentTick: Int,
    allStrokes: List<Stroke>,
    selectedStrokeIds: Set<Long>,
    onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit,
    coordinator: RasterCoordinator,
    mode: RasterMode,
    interactionState: CanvasInteractionState,
    canvasSize: IntSize,
    rasterScope: CoroutineScope
): (Float, Float, Float, Float, Float) -> Unit {
    val rasterCache = coordinator.world
    val tiles = coordinator.tiles
    val dragBackground = coordinator.drag
    val releaseGrace = coordinator.grace

    // Предварительная сборка растров драга.
    //
    // Собираем их, как только выделение появилось (с дебаунсом), а не в момент нажатия:
    // иначе первые кадры жеста рисуются запасным векторным путём, и вход в драг читается
    // как «мигание» резкости. Пока выделения нет — кэш (и ~11–25 МБ битмапов) освобождаем.
    LaunchedEffect(
        coordinator,
        selectedStrokeIds,
        allStrokes,
        if (selectedStrokeIds.isEmpty()) null else viewportState,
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
    val deadline = remember { TransformDeadline() }
    val currentOnTransform by rememberUpdatedState(onTransform)
    val onTransformDebounced: (Float, Float, Float, Float, Float) -> Unit = remember {
        { panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float ->
            deadline.uptimeMs = SystemClock.uptimeMillis() + GESTURE_END_DEBOUNCE_MS
            if (!isViewportTransforming) {
                isViewportTransforming = true
                rasterScope.launch {
                    do {
                        val remaining = deadline.uptimeMs - SystemClock.uptimeMillis()
                        if (remaining <= 0L) break
                        delay(remaining)
                    } while (isActive)
                    isViewportTransforming = false
                }
            }
            currentOnTransform(panX, panY, zoom, centroidX, centroidY)
        }
    }

    // Publish visibility before drawing without launching a coroutine per frame.
    // The cache owns the asynchronous decode jobs across camera updates.
    DisposableEffect(imageCache, boardId, images, viewportState.takeIf { images.isNotEmpty() }, canvasSize, isViewportTransforming) {
        imageCache.prepare(boardId, images, viewportState, canvasSize.width, canvasSize.height, isViewportTransforming)
        onDispose { }
    }

    // Publish the plan during apply, before Canvas records this frame. Launching
    // this in a coroutine can leave tiles.matches one camera update behind for
    // the entire pinch. Bitmap generation still runs on the coordinator's worker.
    DisposableEffect(coordinator, allStrokes, viewportState, canvasSize, isViewportTransforming, contentTick) {
        coordinator.request(mode, allStrokes, quadtree, viewportState, canvasSize, isViewportTransforming)
        onDispose { /* The coordinator owns the tiles across camera updates. */ }
    }

    // Cancel expiration as soon as the next gesture starts or the board changes.
    LaunchedEffect(coordinator, mode, isViewportTransforming) {
        if (!isViewportTransforming && mode != RasterMode.VECTOR) {
            delay(RASTER_IDLE_MS)
            coordinator.trimInactive(mode)
        }
    }

    // Инвалидация «грациозного отпускания» — тоже эффект: draw-фаза не имеет права
    // менять состояние (иначе сброс зависел бы от числа вызовов draw).
    LaunchedEffect(
        releaseGrace.version,
        if (releaseGrace.hasContent) rasterCache.version else 0,
        if (releaseGrace.hasContent) tiles.version else 0,
        allStrokes,
        selectedStrokeIds,
        if (releaseGrace.hasContent) viewportState else null,
        canvasSize,
        interactionState.selectionDragActive
    ) {
        if (!releaseGrace.hasContent) return@LaunchedEffect
        if (interactionState.selectionDragActive) {
            releaseGrace.clear()
            return@LaunchedEffect
        }
        val freshRaster = when (mode) {
            RasterMode.WORLD -> rasterCache.cachedFor(allStrokes) != null
            RasterMode.TILES -> tiles.matches(allStrokes, viewportState, canvasSize.width, canvasSize.height) && tiles.ready
            RasterMode.VECTOR -> true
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
    // `adb shell setprop log.tag.InfCanvasPerf DEBUG`.
    val currentViewport by rememberUpdatedState(viewportState)
    val currentStrokes by rememberUpdatedState(allStrokes)
    val currentSelection by rememberUpdatedState(selectedStrokeIds)
    val currentCanvasSize by rememberUpdatedState(canvasSize)
    val sceneVisibleBuffer = remember { ArrayList<Stroke>(128) }
    val selectionDraggingForLog =
        interactionState.selectionDragActive && selectedStrokeIds.isNotEmpty()
    LaunchedEffect(coordinator, isViewportTransforming, selectionDraggingForLog) {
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
            val screenRasterAllowed = coordinator.mode(strokes, scale) == RasterMode.TILES
            val tilesReady = tiles.matches(strokes, viewport, size.width, size.height) && tiles.ready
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
                    screenWidthPx = if (screenRasterAllowed && tilesReady) size.width else null,
                    dragRasterReady = dragRasterReady,
                    graceActive = graceActive
                ) + " " + coordinator.stats()
            )
            delay(SCENE_LOG_INTERVAL_MS)
        }
    }
    return onTransformDebounced
}
