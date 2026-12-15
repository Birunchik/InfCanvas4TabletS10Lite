package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntRect
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.CanvasGestureHandler
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.renderer.CanvasRenderState

@Composable
internal fun rememberCanvasGestureHandler(
    viewportState: ViewportState,
    activeTool: CanvasTool,
    lassoMode: LassoMode,
    onCapture: (IntRect) -> Unit,
    activeBrush: Brush,
    selectedStrokeIds: Set<Long>,
    selectionBounds: WorldBounds?,
    selectionContour: List<StrokePoint> = emptyList(),
    images: List<BoardImage>,
    selectedImageId: Long?,
    quadtree: Quadtree,
    isZoomLocked: Boolean,
    allowFingerDrawing: Boolean,
    cropMode: Boolean,
    cropImageId: Long?,
    cropInnerRect: CropRect,
    airSelectDeleteEnabled: Boolean,
    renderState: CanvasRenderState,
    interactionState: CanvasInteractionState,
    nextStrokeId: () -> Long,
    onStrokeCommitted: (Stroke) -> Unit,
    onEraseStrokes: (Set<Long>) -> Unit,
    onStrokesSelected: (Set<Long>) -> Unit,
    onLassoSelectionCommitted: (Set<Long>, List<StrokePoint>) -> Unit,
    onMoveSelectedStrokes: (dx: Double, dy: Double) -> Unit,
    // Снимок последнего кадра драга (ReleaseGrace): снимается до коммита перемещения.
    onSelectionDragCommitted: (dx: Double, dy: Double) -> Unit,
    onImageSelected: (Long?) -> Unit,
    onUpdateImageBounds: (Long, WorldBounds) -> Unit,
    onCropRectChanged: (CropRect) -> Unit,
    onEraseSessionBegin: () -> Unit,
    onEraseSessionEnd: () -> Unit,
    onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit
): CanvasGestureHandler {
    // Handler создаётся один раз (remember без ключей), поэтому все изменяемые входы
    // читаются через rememberUpdatedState: замыкания видят актуальные состояние и колбэки.
    val currentViewport by rememberUpdatedState(viewportState)
    val currentTool by rememberUpdatedState(activeTool)
    val currentBrush by rememberUpdatedState(activeBrush)
    val currentSelectedIds by rememberUpdatedState(selectedStrokeIds)
    val currentSelectionBounds by rememberUpdatedState(selectionBounds)
    val currentSelectionContour by rememberUpdatedState(selectionContour)
    val currentImages by rememberUpdatedState(images)
    val currentSelectedImageId by rememberUpdatedState(selectedImageId)
    val currentQuadtree by rememberUpdatedState(quadtree)
    val currentIsZoomLocked by rememberUpdatedState(isZoomLocked)
    val currentAllowFinger by rememberUpdatedState(allowFingerDrawing)
    val currentCropMode by rememberUpdatedState(cropMode)
    val currentCropImageId by rememberUpdatedState(cropImageId)
    val currentCropInnerRect by rememberUpdatedState(cropInnerRect)
    val currentAirSelectDelete by rememberUpdatedState(airSelectDeleteEnabled)

    // rememberUpdatedState: генератор id приходит из ViewModel и теоретически может
    // смениться; handler создаётся один раз, поэтому читаем актуальную ссылку.
    val currentNextStrokeId by rememberUpdatedState(nextStrokeId)

    val currentOnCommit by rememberUpdatedState(onStrokeCommitted)
    // Обёртка чистит pathCache до вызова ViewModel: удалённый штрих не должен остаться
    // в кеше геометрии, иначе он «мигнёт» при следующей перерисовке.
    val currentOnErase by rememberUpdatedState<(Set<Long>) -> Unit> { erasedIds ->
        renderState.pathCache.removeStrokes(erasedIds)
        onEraseStrokes(erasedIds)
    }
    val currentOnSelect by rememberUpdatedState(onStrokesSelected)
    val currentMode by rememberUpdatedState(lassoMode)
    val currentCapture by rememberUpdatedState(onCapture)
    val currentOnLassoSelect by rememberUpdatedState(onLassoSelectionCommitted)
    val currentOnMoveSelected by rememberUpdatedState(onMoveSelectedStrokes)
    val currentOnSelectionDragCommitted by rememberUpdatedState(onSelectionDragCommitted)
    val currentOnImageSelected by rememberUpdatedState(onImageSelected)
    val currentOnUpdateImageBounds by rememberUpdatedState(onUpdateImageBounds)
    val currentOnCropRectChanged by rememberUpdatedState(onCropRectChanged)
    val currentOnEraseSessionBegin by rememberUpdatedState(onEraseSessionBegin)
    val currentOnEraseSessionEnd by rememberUpdatedState(onEraseSessionEnd)
    val currentOnTransform by rememberUpdatedState(onTransform)

    return remember {
        CanvasGestureHandler(
            renderState = renderState,
            interactionState = interactionState,
            viewportState = { currentViewport },
            activeTool = { currentTool },
            activeBrush = { currentBrush },
            selectedStrokeIds = { currentSelectedIds },
            selectionBounds = { currentSelectionBounds },
            selectionContour = { currentSelectionContour },
            images = { currentImages },
            selectedImageId = { currentSelectedImageId },
            quadtree = { currentQuadtree },
            isZoomLocked = { currentIsZoomLocked },
            allowFingerDrawing = { currentAllowFinger },
            cropMode = { currentCropMode },
            cropImageId = { currentCropImageId },
            cropInnerRect = { currentCropInnerRect },
            airSelectDeleteEnabled = { currentAirSelectDelete },
            nextStrokeId = { currentNextStrokeId() },
            onStrokeCommitted = currentOnCommit,
            onEraseStrokes = currentOnErase,
            onStrokesSelected = currentOnSelect,
            lassoMode = { currentMode },
            onCapture = { currentCapture(it) },
            onLassoSelectionCommitted = { ids, contour -> currentOnLassoSelect(ids, contour) },
            onMoveSelectedStrokes = currentOnMoveSelected,
            onSelectionDragCommitted = currentOnSelectionDragCommitted,
            onImageSelected = currentOnImageSelected,
            onUpdateImageBounds = currentOnUpdateImageBounds,
            onCropRectChanged = currentOnCropRectChanged,
            onEraseSessionBegin = currentOnEraseSessionBegin,
            onEraseSessionEnd = currentOnEraseSessionEnd,
            onTransform = currentOnTransform,
            onStateChanged = { renderState.invalidate() }
        )
    }
}

/**
 * Устанавливает pointer-handler'ы для Canvas.
 *
 * Порядок модификаторов важен:
 *  1) pointerInteropFilter — MotionEvent для стилуса/пера (interop);
 *  2) pointerInput — stylus hover (awaitPointerEventScope);
 *  3) pointerInput — основной жест-детектор (awaitEachGesture).
 *
 * Сам `detectCanvasGestures` внутри дергает `handleViewportPanZoom` и др. из `CanvasGestures.kt`.
 */
internal fun Modifier.canvasGestures(
    gestureHandler: CanvasGestureHandler,
    pathCache: StrokeGeometryCache
): Modifier = this
    .pointerInteropFilter { motionEvent ->
        gestureHandler.handlePointerInterop(motionEvent)
    }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            with(gestureHandler) { observeStylusHover() }
        }
    }
    .pointerInput(Unit) {
        awaitEachGesture {
            // pointerInput(Unit): перезапуск на каждый кадр убил бы текущий жест. Актуальность
            // данных обеспечивает rememberUpdatedState выше, а не ключи модификатора.
            with(gestureHandler) { detectCanvasGestures(pathCache) }
        }
    }
