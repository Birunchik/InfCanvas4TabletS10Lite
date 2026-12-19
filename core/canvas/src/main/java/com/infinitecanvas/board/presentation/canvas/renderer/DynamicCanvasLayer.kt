package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.BoardImageCache
import com.infinitecanvas.board.presentation.canvas.CanvasGestureHandler
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
import com.infinitecanvas.board.presentation.canvas.renderer.CanvasRenderState
import com.infinitecanvas.board.presentation.canvas.renderer.drawActiveStroke
import com.infinitecanvas.board.presentation.canvas.renderer.drawDraggedSelection
import com.infinitecanvas.board.presentation.canvas.renderer.drawLassoPreview
import com.infinitecanvas.board.presentation.canvas.renderer.drawPinnedImages
import com.infinitecanvas.board.presentation.canvas.renderer.drawScreenOverlays
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun DynamicCanvasLayer(
    quadtree: Quadtree,
    boardId: Long,
    viewportState: ViewportState,
    images: List<BoardImage>,
    selectedImageId: Long?,
    imageCache: BoardImageCache,
    imageLoadTick: Int,
    allStrokes: List<Stroke>,
    activeBrush: Brush,
    selectedStrokeIds: Set<Long>,
    selectionBounds: WorldBounds?,
    cropMode: Boolean,
    cropImageId: Long?,
    cropInnerRect: CropRect,
    coordinator: RasterCoordinator,
    mode: RasterMode,
    renderState: CanvasRenderState,
    interactionState: CanvasInteractionState,
    gestureHandler: CanvasGestureHandler,
    visibleBounds: WorldBounds,
    canvasSize: IntSize,
    currentScaleFloat: Float
) {
    val dragBackground = coordinator.drag
    val releaseGrace = coordinator.grace
    // ── Слой 2: то, что меняется на кадр жеста ───────────────────────────────────
    // Translate an already recorded selection instead of recording the bitmap and
    // dashed outline again. Pinned images and partially clipped selections still
    // need independent screen-space drawing.
    // World photos stay in StaticCanvasLayer. Only pinned photos and image
    // controls share this layer with the translated strokes.
    val pinnedImages = remember(images) { images.filter { it.isPinned } }
    val movingLayer = interactionState.selectionDragActive && selectionBounds != null &&
        selectedStrokeIds.isNotEmpty() && pinnedImages.isEmpty() && selectedImageId == null && !cropMode &&
        visibleBounds.minX <= selectionBounds.minX && visibleBounds.maxX >= selectionBounds.maxX &&
        visibleBounds.minY <= selectionBounds.minY && visibleBounds.maxY >= selectionBounds.maxY &&
        dragBackground.version > 0 && dragBackground.cachedFor(
            allStrokes, selectedStrokeIds, viewportState, canvasSize.width, canvasSize.height
        )?.selection != null
    val dynamicModifier = if (movingLayer) {
        Modifier.fillMaxSize().graphicsLayer {
            translationX = (interactionState.selectionDragDx * viewportState.scale).toFloat()
            translationY = (interactionState.selectionDragDy * viewportState.scale).toFloat()
        }
    } else Modifier.fillMaxSize()
    Canvas(modifier = dynamicModifier) {
        @Suppress("UNUSED_EXPRESSION")
        imageLoadTick
        // activeTick: перерисовка при мутации gesture handler (рисование, лассо, ластик).
        @Suppress("UNUSED_EXPRESSION")
        renderState.activeTick
        @Suppress("UNUSED_EXPRESSION")
        interactionState.selectionDragActive
        @Suppress("UNUSED_EXPRESSION")
        dragBackground.version

        val hasSelection = selectedStrokeIds.isNotEmpty()
        val selectionDragging = interactionState.selectionDragActive && hasSelection
        val dragDx = if (movingLayer) 0.0 else gestureHandler.selectionDragDx
        val dragDy = if (movingLayer) 0.0 else gestureHandler.selectionDragDy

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
            mode != RasterMode.VECTOR &&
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

        // Most pinch frames have no world-space overlay to record.
        val vectorDrag = selectionDragging && selectionRaster == null
        if (!vectorDrag && gestureHandler.activePoints.isEmpty() && gestureHandler.lassoPoints.size < 2) {
            if (renderState.activeStrokeCache.pointCount != 0) renderState.activeStrokeCache.reset()
        } else withTransform({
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
            if (vectorDrag) {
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
            images = pinnedImages,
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
            outline = renderState.selectionOutline,
            dragDx = dragDx,
            dragDy = dragDy,
            imageHandleCorners = renderState.imageHandleCorners
        )
    }
}
