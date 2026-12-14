package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.presentation.canvas.CanvasInteractionState
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache

internal class SelectionGestureHandler(
    private val viewportState: () -> ViewportState,
    private val selectedStrokeIds: () -> Set<Long>,
    private val interactionState: CanvasInteractionState,
    private val onMoveSelectedStrokes: (dx: Double, dy: Double) -> Unit,
    // Снимок последнего кадра драга для «грациозного отпускания» (ReleaseGrace).
    // Вызывается ДО onMoveSelectedStrokes: пока модель не мутирована, кэш фона валиден.
    private val onSelectionDragCommitted: (dx: Double, dy: Double) -> Unit,
    private val onStateChanged: () -> Unit
) {
    val selectionDragDx: Double get() = interactionState.selectionDragDx
    val selectionDragDy: Double get() = interactionState.selectionDragDy

    suspend fun AwaitPointerEventScope.handleSelectionDrag(
        pointerId: PointerId,
        startWorldX: Double,
        startWorldY: Double,
        pathCache: StrokeGeometryCache
    ) {
        var lastWorldX = startWorldX
        var lastWorldY = startWorldY
        interactionState.selectionDragDx = 0.0
        interactionState.selectionDragDy = 0.0
        // Старт жеста: статический слой перерисовывается один раз (начинает собирать фон
        // «всё, кроме выделенного»), дальше его не трогаем.
        interactionState.selectionDragActive = true
        onStateChanged()

        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull()

                if (change == null || !change.pressed) {
                    change?.consume()
                    if (interactionState.selectionDragDx != 0.0 || interactionState.selectionDragDy != 0.0) {
                        val dx = interactionState.selectionDragDx
                        val dy = interactionState.selectionDragDy
                        // Снимок «до»: onMoveSelectedStrokes заменит список штрихов, и кэш
                        // фона драга перестанет совпадать по ключу.
                        onSelectionDragCommitted(dx, dy)
                        pathCache.shiftCachedStrokes(selectedStrokeIds(), dx, dy)
                        onMoveSelectedStrokes(dx, dy)
                    }
                    interactionState.selectionDragDx = 0.0
                    interactionState.selectionDragDy = 0.0
                    break
                } else {
                    val currWX = viewportState().screenToWorldX(change.position.x)
                    val currWY = viewportState().screenToWorldY(change.position.y)
                    interactionState.selectionDragDx += (currWX - lastWorldX)
                    interactionState.selectionDragDy += (currWY - lastWorldY)
                    lastWorldX = currWX
                    lastWorldY = currWY
                    change.consume()
                    // onStateChanged() здесь НЕ зовём: смещение драга читает только
                    // динамический слой Canvas, и он инвалидируется сам по чтению
                    // selectionDragDx/Dy. Иначе каждый кадр перерисовывалась бы вся сцена
                    // (сетка, фото, тысячи штрихов) — именно это и стоило 10+ мс на кадр.
                }
            }
        } finally {
            interactionState.selectionDragActive = false
            onStateChanged()
        }
    }
}
