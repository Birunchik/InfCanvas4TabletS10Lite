package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.BoardImageCache
import com.infinitecanvas.board.presentation.canvas.CanvasGestureHandler
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterLod
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
import com.infinitecanvas.board.presentation.canvas.renderer.CanvasRenderState
import com.infinitecanvas.board.presentation.canvas.renderer.drawBaseStrokes
import com.infinitecanvas.board.presentation.canvas.renderer.drawBatchedWorldGrid
import com.infinitecanvas.board.presentation.canvas.renderer.drawCachedGeometry
import com.infinitecanvas.board.presentation.canvas.renderer.drawStrokeLayers
import com.infinitecanvas.board.presentation.canvas.renderer.drawUnpinnedImages
import kotlin.math.roundToInt

@Composable
internal fun StaticCanvasLayer(
    quadtree: Quadtree,
    boardId: Long,
    viewportState: ViewportState,
    images: List<BoardImage>,
    imageCache: BoardImageCache,
    imageLoadTick: Int,
    contentTick: Int,
    allStrokes: List<Stroke>,
    selectedStrokeIds: Set<Long>,
    gridColor: Color,
    coordinator: RasterCoordinator,
    mode: RasterMode,
    renderState: CanvasRenderState,
    interactionState: CanvasInteractionState,
    gestureHandler: CanvasGestureHandler,
    visibleBounds: WorldBounds
) {
    val rasterCache = coordinator.world
    val tiles = coordinator.tiles
    val dragBackground = coordinator.drag
    val releaseGrace = coordinator.grace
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
        tiles.version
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
            val world = !selectionDragging && mode == RasterMode.WORLD
            val tiled = !selectionDragging && mode == RasterMode.TILES
            val lodRaster = if (world) rasterCache.cachedFor(allStrokes) else null
            val prefix = if (world) rasterCache.prefixFor(allStrokes) else null
            if (lodRaster != null) {
                // LOD рисуем в SCREEN-space с целыми координатами. Внутри world-трансформа
                // смещение растра приходилось на дробные экранные пиксели, и Skia
                // семплировала весь битмап билинейно — сцена после отпускания жеста
                // выглядела мыльнее, чем та же сцена в 1:1 во время жеста («мигание»
                // резкости на отпускании).
                drawLodInScreenSpace(lodRaster, viewportState)
            } else if (prefix != null) {
                drawLodInScreenSpace(prefix, viewportState)
                withTransform({
                    translate(viewportState.offsetX.toFloat(), viewportState.offsetY.toFloat())
                    scale(viewportState.scale.toFloat(), viewportState.scale.toFloat(), Offset.Zero)
                }) {
                    for (i in rasterCache.prefixSize until allStrokes.size) {
                        drawCachedGeometry(renderState.pathCache.getOrBuild(allStrokes[i]))
                    }
                }
            } else if ((world || tiled) &&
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
            } else if (tiled && tiles.matches(
                    allStrokes, viewportState, canvasWidth.roundToInt(), canvasHeight.roundToInt()
                )
            ) {
                tiles.draw(this, viewportState, renderState.pathCache)
            } else {
                quadtree.query(visibleBounds, renderState.visibleStrokesBuffer)
                renderState.sortVisibleStrokesIfChanged()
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
