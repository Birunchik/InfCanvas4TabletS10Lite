package com.infinitecanvas.board.presentation.canvas

import android.view.MotionEvent
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.gestures.ImageGestureHandler
import com.infinitecanvas.board.presentation.canvas.gestures.LassoGestureHandler
import com.infinitecanvas.board.presentation.canvas.gestures.SelectionGestureHandler
import com.infinitecanvas.board.presentation.canvas.gestures.StrokeOrEraserGestureHandler
import com.infinitecanvas.board.presentation.canvas.gestures.StylusButtonManager
import com.infinitecanvas.board.presentation.canvas.gestures.ViewportGestureHandler
import com.infinitecanvas.board.presentation.canvas.gestures.consumeUntilAllUp
import com.infinitecanvas.board.presentation.canvas.gestures.eraserScreenRadiusPx
import com.infinitecanvas.board.presentation.canvas.renderer.CanvasRenderState

/**
 * Живёт в remember и не пересоздаётся между рекомпозициями, поэтому все зависимости —
 * лямбды-провайдеры: они читают актуальные значения, не перезапуская pointerInput.
 */
internal class CanvasGestureHandler(
    private val renderState: CanvasRenderState,
    private val interactionState: CanvasInteractionState,
    private val viewportState: () -> ViewportState,
    private val activeTool: () -> CanvasTool,
    private val activeBrush: () -> Brush,
    private val selectedStrokeIds: () -> Set<Long>,
    private val lassoMode: () -> LassoMode = { LassoMode.FREEHAND },
    private val onCapture: (androidx.compose.ui.unit.IntRect) -> Unit = {},
    private val selectionBounds: () -> WorldBounds?,
    private val selectionContour: () -> List<StrokePoint> = { emptyList() },
    private val images: () -> List<BoardImage>,
    private val selectedImageId: () -> Long?,
    private val quadtree: () -> Quadtree,
    private val isZoomLocked: () -> Boolean,
    private val allowFingerDrawing: () -> Boolean,
    private val cropMode: () -> Boolean,
    private val cropImageId: () -> Long?,
    private val cropInnerRect: () -> CropRect,
    private val airSelectDeleteEnabled: () -> Boolean,
    private val nextStrokeId: () -> Long,
    private val onStrokeCommitted: (Stroke) -> Unit,
    private val onEraseStrokes: (Set<Long>) -> Unit,
    private val onStrokesSelected: (Set<Long>) -> Unit,
    private val onLassoSelectionCommitted: (Set<Long>, List<StrokePoint>) -> Unit,
    private val onMoveSelectedStrokes: (dx: Double, dy: Double) -> Unit,
    // Снимок последнего кадра драга для «грациозного отпускания» (ReleaseGrace).
    private val onSelectionDragCommitted: (dx: Double, dy: Double) -> Unit,
    private val onImageSelected: (Long?) -> Unit,
    private val onUpdateImageBounds: (imageId: Long, newBounds: WorldBounds) -> Unit,
    private val onCropRectChanged: (CropRect) -> Unit,
    private val onEraseSessionBegin: () -> Unit,
    private val onEraseSessionEnd: () -> Unit,
    private val onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit,
    private val onStateChanged: () -> Unit
) {
    private val stylusManager = StylusButtonManager(
        activeTool = activeTool,
        onStateChanged = onStateChanged,
        viewportState = viewportState,
        quadtree = quadtree,
        airSelectDeleteEnabled = airSelectDeleteEnabled,
        onAirEraseStrokes = onEraseStrokes
    )
    private val imageHandler = ImageGestureHandler(
        viewportState = viewportState,
        images = images,
        selectedImageId = selectedImageId,
        onImageSelected = onImageSelected,
        onUpdateImageBounds = onUpdateImageBounds,
        onStateChanged = onStateChanged
    )
    private val selectionHandler = SelectionGestureHandler(
        viewportState = viewportState,
        selectedStrokeIds = selectedStrokeIds,
        interactionState = interactionState,
        onMoveSelectedStrokes = onMoveSelectedStrokes,
        onSelectionDragCommitted = onSelectionDragCommitted,
        onStateChanged = onStateChanged
    )
    private val lassoHandler = LassoGestureHandler(
        viewportState = viewportState,
        quadtree = quadtree,
        selectedImageId = selectedImageId,
        interactionState = interactionState,
        onLassoSelectionCommitted = onLassoSelectionCommitted,
        onImageSelected = onImageSelected,
        onLassoPosChanged = stylusManager::updateLassoPos,
        onLassoPosCleared = stylusManager::clearLassoPos,
        onStateChanged = onStateChanged
    )
    private val strokeOrEraserHandler = StrokeOrEraserGestureHandler(
        viewportState = viewportState,
        activeBrush = activeBrush,
        activeTool = activeTool,
        selectedImageId = selectedImageId,
        quadtree = quadtree,
        renderState = renderState,
        stylusManager = stylusManager,
        interactionState = interactionState,
        isZoomLocked = isZoomLocked,
        nextStrokeId = nextStrokeId,
        onStrokeCommitted = onStrokeCommitted,
        onEraseStrokes = onEraseStrokes,
        onImageSelected = onImageSelected,
        onTransform = onTransform,
        onEraseSessionBegin = onEraseSessionBegin,
        onEraseSessionEnd = onEraseSessionEnd,
        onStateChanged = onStateChanged
    )
    private val viewportHandler = ViewportGestureHandler(
        isZoomLocked = isZoomLocked,
        onTransform = onTransform
    )

    // State-списки, а не обычные: их мутирует жест, а Canvas читает размер в draw-фазе.
    val activePoints: List<StrokePoint> get() = interactionState.activePoints
    val lassoPoints: List<StrokePoint> get() = interactionState.lassoPoints
    var selectionDragDx: Double
        get() = selectionHandler.selectionDragDx
        set(_) {}
    var selectionDragDy: Double
        get() = selectionHandler.selectionDragDy
        set(_) {}

    val previewImageId: Long? get() = imageHandler.previewImageId
    val previewImageBounds: WorldBounds? get() = imageHandler.previewImageBounds
    val eraserScreenPos: Offset? get() = stylusManager.eraserScreenPos
    val lassoScreenPos: Offset? get() = stylusManager.lassoScreenPos
    val eraserScreenRadius: Float get() = eraserScreenRadiusPx(activeBrush().baseSize)

    val selectedContour: List<StrokePoint> get() = selectionContour()

    val lassoWorldPath: Path get() = interactionState.lassoWorldPath

    fun handlePointerInterop(motionEvent: MotionEvent): Boolean =
        stylusManager.handlePointerInterop(motionEvent)

    suspend fun AwaitPointerEventScope.observeStylusHover() {
        with(stylusManager) { observeHover() }
    }

    suspend fun AwaitPointerEventScope.detectCanvasGestures(pathCache: StrokeGeometryCache) {
        // Приоритеты: crop → драг выделения → картинки → лассо → ластик/рисование.
        while (true) {
            val firstDown = awaitFirstDown(requireUnconsumed = false)
            val isStylusOrEraser = firstDown.type == PointerType.Stylus || firstDown.type == PointerType.Eraser
            val isSingleFingerAllowed = allowFingerDrawing() && firstDown.type == PointerType.Touch

            val vp = viewportState()
            val worldDownX = vp.screenToWorldX(firstDown.position.x)
            val worldDownY = vp.screenToWorldY(firstDown.position.y)

            val imageHit = imageHandler.evaluateHit(firstDown.position, worldDownX, worldDownY, vp)

            // Ластик включается тремя путями: тип пера, зажатая кнопка стилуса или вторичная кнопка.
            // Вторичная кнопка не считается ластиком, если зажата кнопка лассо.
            val isForcedEraser = firstDown.type == PointerType.Eraser ||
                    stylusManager.isHardwareEraserHeld ||
                    (currentEvent.buttons.isSecondaryPressed && !stylusManager.isHardwareLassoHeld)

            val isLassoMode = !isForcedEraser &&
                    (activeTool() == CanvasTool.LASSO || stylusManager.isHardwareLassoHeld)

            // 0. Приоритет: модальный crop-режим — реагирует только на углы области обрезки.
            val activeCropImageId = cropImageId()
            if (cropMode() && activeCropImageId != null) {
                val cropImg = images().firstOrNull { it.id == activeCropImageId }
                val cropCorner = cropImg?.let {
                    imageHandler.detectCropCorner(firstDown.position, it, vp, cropInnerRect())
                }
                firstDown.consume()
                if (cropImg != null && cropCorner != null) {
                    with(imageHandler) {
                        handleImageCrop(firstDown.id, cropImg, cropCorner, cropInnerRect(), onCropRectChanged)
                    }
                } else {
                    consumeUntilAllUp()
                }
                continue
            }

            // Аппаратное лассо остаётся свободным. Снимок можно начать поверх фото и выделения.
            val mode = if (isLassoMode && activeTool() == CanvasTool.LASSO && !stylusManager.isHardwareLassoHeld)
                lassoMode() else LassoMode.FREEHAND
            if (mode == LassoMode.SCREENSHOT) {
                firstDown.consume()
                with(lassoHandler) { handleRectangle(firstDown, onCapture) }
                continue
            }

            // 1. Приоритет: Перетаскивание выделения лассо (пальцем или пером).
            val bounds = selectionBounds()
            val isDraggingSelection = !isForcedEraser &&
                    bounds != null &&
                    selectedStrokeIds().isNotEmpty() &&
                    (if (selectedContour.size >= 3) selectionContains(selectedContour, worldDownX, worldDownY)
                    else worldDownX in bounds.minX..bounds.maxX && worldDownY in bounds.minY..bounds.maxY)

            // Палец без права рисования уходит в pan/zoom ТОЛЬКО если он не в режиме лассо
            // и не тянет выделение и не трогает картинку. В режиме лассо палец рисует лассо,
            // поэтому pan для него не срабатывает (иначе лассо пальцем было бы недоступно).
            val isFingerPan = !isStylusOrEraser && !isSingleFingerAllowed &&
                    !isLassoMode && !isDraggingSelection && !imageHit.allowsTouchInteraction
            if (isFingerPan) {
                with(viewportHandler) { handleViewportPanZoom() }
                continue
            }

            val pointerId = firstDown.id
            firstDown.consume()

            if (isDraggingSelection) {
                with(selectionHandler) {
                    handleSelectionDrag(pointerId, worldDownX, worldDownY, pathCache)
                }
                continue
            }

            // 2. Приоритет: Манипуляции с выделенной или закреплённой картинкой
            val handledImage = with(imageHandler) {
                tryHandleImmediateGesture(
                    firstDown = firstDown,
                    hit = imageHit,
                    isStylusOrEraser = isStylusOrEraser,
                    isForcedEraser = isForcedEraser,
                    isLassoMode = isLassoMode,
                    worldDownX = worldDownX,
                    worldDownY = worldDownY
                )
            }
            if (handledImage) continue

            // 3. Приоритет: Лассо
            if (isLassoMode) {
                with(lassoHandler) {
                    if (mode == LassoMode.RECTANGLE) handleRectangle(firstDown, null)
                    else handleLassoGesture(firstDown, pointerId)
                }
                continue
            }

            if (selectedStrokeIds().isNotEmpty()) {
                onStrokesSelected(emptySet())
            }

            // 4. Приоритет: Ластик, рисование штриха или тап по обычной картинке
            val tappedUnselectedImage = if (!isStylusOrEraser && !isForcedEraser) imageHit.hitUnpinnedImg else null
            with(strokeOrEraserHandler) {
                handleStrokeOrEraserGesture(
                    firstDown = firstDown,
                    pointerId = pointerId,
                    isStylusOrEraser = isStylusOrEraser,
                    isSingleFingerAllowed = isSingleFingerAllowed,
                    isForcedEraser = isForcedEraser,
                    tappedUnselectedImage = tappedUnselectedImage,
                    pathCache = pathCache
                )
            }
        }
    }
}
