package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerId
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.LassoSelector
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState

internal class LassoGestureHandler(
    private val viewportState: () -> ViewportState,
    private val quadtree: () -> Quadtree,
    private val selectedImageId: () -> Long?,
    private val interactionState: CanvasInteractionState,
    private val onLassoSelectionCommitted: (Set<Long>) -> Unit,
    private val onImageSelected: (Long?) -> Unit,
    private val onLassoPosChanged: (Offset) -> Unit,
    private val onLassoPosCleared: () -> Unit,
    private val onStateChanged: () -> Unit
) {
    val lassoPoints = interactionState.lassoPoints
    val lassoWorldPath: Path = interactionState.lassoWorldPath

    suspend fun AwaitPointerEventScope.handleLassoGesture(
        firstDown: PointerInputChange,
        pointerId: PointerId
    ) {
        // Картинку снимаем с выделения сразу (лассо работает со штрихами); выделение
        // штрихов НЕ трогаем — итоговое выделение фиксируется только по отпусканию
        // (см. onLassoSelectionCommitted), чтобы undo/redo видел состояние «до лассо».
        if (selectedImageId() != null) onImageSelected(null)

        lassoPoints.clear()
        lassoWorldPath.reset()
        appendFilteredPoints(firstDown, viewportState(), lassoPoints, minStepPx = 6.0, incrementalPath = lassoWorldPath)
        onLassoPosChanged(firstDown.position)
        onStateChanged()

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull()

            if (change == null || !change.pressed) {
                if (change != null) {
                    appendFilteredPoints(change, viewportState(), lassoPoints, minStepPx = 6.0, incrementalPath = lassoWorldPath)
                    change.consume()
                }
                val foundIds = LassoSelector.findSelectedStrokeIds(lassoPoints, quadtree())
                onLassoSelectionCommitted(foundIds)
                lassoPoints.clear()
                lassoWorldPath.reset()
                onLassoPosCleared()
                onStateChanged()
                break
            } else {
                if (appendFilteredPoints(change, viewportState(), lassoPoints, minStepPx = 6.0, incrementalPath = lassoWorldPath)) {
                    onStateChanged()
                }
                onLassoPosChanged(change.position)
                change.consume()
            }
        }
    }
}
