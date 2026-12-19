package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.LassoSelector
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState

internal class LassoGestureHandler(
    private val viewportState: () -> ViewportState,
    private val quadtree: () -> Quadtree,
    private val selectedImageId: () -> Long?,
    private val interactionState: CanvasInteractionState,
    private val onLassoSelectionCommitted: (Set<Long>, List<StrokePoint>) -> Unit,
    private val onImageSelected: (Long?) -> Unit,
    private val onLassoPosChanged: (Offset) -> Unit,
    private val onLassoPosCleared: () -> Unit,
    private val onStateChanged: () -> Unit
) {
    val lassoPoints = interactionState.lassoPoints
    val lassoWorldPath: Path = interactionState.lassoWorldPath

    suspend fun AwaitPointerEventScope.handleRectangle(
        down: PointerInputChange,
        capture: ((IntRect) -> Unit)?
    ) {
        if (capture == null && selectedImageId() != null) onImageSelected(null)
        val start = down.position
        val vp = viewportState()
        val isStylus = down.type == PointerType.Stylus
        try {
            if (isStylus) onLassoPosChanged(start)
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull { it.id == down.id } ?: return
                if (event.changes.any { it.id != down.id && it.pressed } || change.isConsumed) return
                change.consume()
                val x = change.position.x.coerceIn(0f, size.width.toFloat())
                val y = change.position.y.coerceIn(0f, size.height.toFloat())
                if (isStylus && change.pressed) onLassoPosChanged(Offset(x, y))
                val rect = IntRect(
                    minOf(start.x, x).roundToInt(), minOf(start.y, y).roundToInt(),
                    maxOf(start.x, x).roundToInt(), maxOf(start.y, y).roundToInt()
                )
                lassoPoints.clear()
                lassoWorldPath.reset()
                if (rect.width >= 2 && rect.height >= 2) {
                    val left = vp.screenToWorldX(rect.left.toFloat())
                    val right = vp.screenToWorldX(rect.right.toFloat())
                    val top = vp.screenToWorldY(rect.top.toFloat())
                    val bottom = vp.screenToWorldY(rect.bottom.toFloat())
                    lassoPoints.add(StrokePoint(left, top, 1f))
                    lassoPoints.add(StrokePoint(right, top, 1f))
                    lassoPoints.add(StrokePoint(right, bottom, 1f))
                    lassoPoints.add(StrokePoint(left, bottom, 1f))
                    lassoWorldPath.moveTo(left.toFloat(), top.toFloat())
                    lassoWorldPath.lineTo(right.toFloat(), top.toFloat())
                    lassoWorldPath.lineTo(right.toFloat(), bottom.toFloat())
                    lassoWorldPath.lineTo(left.toFloat(), bottom.toFloat())
                    lassoWorldPath.close()
                }
                onStateChanged()
                if (!change.pressed) {
                    if (capture != null) {
                        if (lassoPoints.isNotEmpty()) capture(rect)
                    } else {
                        onLassoSelectionCommitted(
                            LassoSelector.findSelectedStrokeIds(lassoPoints, quadtree()), lassoPoints.toList()
                        )
                    }
                    return
                }
            }
        } finally {
            lassoPoints.clear()
            lassoWorldPath.reset()
            onLassoPosCleared()
            onStateChanged()
        }
    }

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
                onLassoSelectionCommitted(foundIds, lassoPoints.toList())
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
