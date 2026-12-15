package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal class DragSelection {
    private var visit: ((Int) -> Unit)? = null

    // Инвертируем только диапазон между точкой удержания и пальцем.
    // При сужении повторная инверсия возвращает исходное состояние.
    fun start(index: Int, toggle: (Int) -> Unit) {
        var end = index
        toggle(index)
        visit = { target ->
            while (end != target) {
                val next = if (end < target) end + 1 else end - 1
                val shrinking = (end < index && next > end) || (end > index && next < end)
                toggle(if (shrinking) end else next)
                end = next
            }
        }
    }

    fun moveTo(index: Int) = visit?.invoke(index)

    fun finish() {
        visit = null
    }

    val active get() = visit != null
}

// combinedClickable элемента распознаёт удержание. До него прокрутка работает как обычно.
internal fun Modifier.dragSelection(
    selection: DragSelection,
    scrollable: ScrollableState,
    indexAt: PointerInputScope.(Offset) -> Int?
) = pointerInput(selection, scrollable) {
    val edge = 56.dp.toPx()
    val maxSpeed = 640.dp.toPx()
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            selection.finish()
            var scrolling: Job? = null
            var position = down.position
            var speed = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull() ?: break
                    if (change.id != down.id || !change.pressed) break
                    if (!selection.active || change.position == change.previousPosition) continue
                    change.consume()
                    position = change.position.copy(y = change.position.y.coerceIn(0f, size.height - 1f))
                    indexAt(position)?.let(selection::moveTo)
                    speed = maxSpeed * when {
                        position.y < edge -> position.y / edge - 1f
                        position.y > size.height - edge -> 1f - (size.height - position.y) / edge
                        else -> 0f
                    }
                    if (speed == 0f) {
                        scrolling?.cancel()
                    } else if (scrolling?.isActive != true) {
                        scrolling = launch {
                            scrollable.scroll {
                                var previous = withFrameNanos { it }
                                while (selection.active) {
                                    val now = withFrameNanos { it }
                                    val seconds = (now - previous).coerceAtMost(50_000_000L) / 1e9f
                                    previous = now
                                    if (scrollBy(speed * seconds) == 0f) break
                                    indexAt(position)?.let(selection::moveTo)
                                }
                            }
                        }
                    }
                }
            } finally {
                scrolling?.cancel()
                selection.finish()
            }
        }
    }
}
