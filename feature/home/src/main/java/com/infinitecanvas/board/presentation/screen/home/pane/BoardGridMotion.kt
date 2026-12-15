package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.presentation.screen.home.FolderFilter
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition
import kotlin.math.roundToInt

private fun LazyGridState.visibleBounds() = layoutInfo.visibleItemsInfo.associate {
    it.key to Rect(it.offset.toOffset(), it.size.toSize())
}

private class GridHistory {
    var last: BoardGridMotion? = null
}

@Composable
internal fun rememberBoardGridMotion(
    grid: LazyGridState,
    columns: BoardGridSize,
    order: BoardSortOrder,
    indicesById: Map<Long, Int>,
    pinned: Set<Long>,
    filter: FolderFilter,
    searchQuery: String,
    onGridSettled: (Set<Long>) -> Unit
): BoardGridMotion {
    val history = remember(grid, filter, searchQuery) { GridHistory() }
    // В «Все доски» перенос меняет дату и место доски, но набор ID остаётся прежним.
    val motion = remember(history, columns, order, indicesById, pinned) {
        val previous = history.last
        // До перемера LazyVerticalGrid ещё содержит старые координаты. Прокрутка
        // сама по себе не должна ни запускать переход, ни пересобирать сетку.
        val start = Snapshot.withoutReadObservation {
            previous?.currentBounds()?.filterKeys { it !is Long || it in indicesById }.orEmpty()
        }
        BoardGridMotion(grid, start, pinned, previous?.pinned ?: pinned)
    }
    SideEffect { history.last = motion }
    LaunchedEffect(motion) {
        motion.run()
        onGridSettled(indicesById.keys)
    }
    return motion
}

internal class BoardGridMotion(
    private val grid: LazyGridState,
    private val start: Map<Any, Rect>,
    val pinned: Set<Long>,
    private val oldPinned: Set<Long>
) {
    private val progress = Animatable(if (start.isEmpty()) 1f else 0f)
    private val destinations by derivedStateOf { grid.visibleBounds() }
    val running by derivedStateOf { progress.value < 1f }

    suspend fun run() = progress.animateLibraryTransition(true, 380)

    val showPinnedTitle get() = pinned.isNotEmpty() || (running && oldPinned.isNotEmpty())

    fun pinnedTitle(): Modifier = Modifier.graphicsLayer {
        alpha = when {
            pinned.isEmpty() -> 1f - progress.value
            oldPinned.isEmpty() -> progress.value
            else -> 1f
        }
    }

    // При повторном выборе начинаем с текущего кадра, а не с прежней цели.
    fun currentBounds(): Map<Any, Rect> {
        val t = progress.value
        if (t == 1f) return grid.visibleBounds()
        return destinations.mapValues { (key, end) ->
            start[key]?.let { from ->
                Rect(position(from, end, t), end.size.copy(width = lerp(from, end, t).width))
            } ?: end
        }
    }

    // Встречные карточки проходят по разным дугам, чтобы не совпасть в середине пути.
    private fun position(from: Rect, end: Rect, t: Float): Offset {
        val point = lerp(from, end, t).topLeft
        if (kotlin.math.abs(from.width - end.width) > 1f) return point
        val delta = end.topLeft - from.topLeft
        val bend = 4f * t * (1f - t)
        val limit = end.width * 0.13f
        return point + Offset(
            (-delta.y * 0.13f).coerceIn(-limit, limit),
            (delta.x * 0.13f).coerceIn(-limit, limit)
        ) * bend
    }

    fun item(key: Any): Modifier {
        if (!running) return Modifier
        val from = start[key]
        val changed = key is Long && (key in pinned) != (key in oldPinned)
        val moving = Modifier.zIndex(if (changed) 1f else 0f).graphicsLayer {
            val t = progress.value
            if (t >= 1f) return@graphicsLayer
            val end = destinations[key] ?: return@graphicsLayer
            if (from == null) {
                // Карточки, ранее находившиеся ниже видимой области.
                alpha = t
                translationY = (1f - t) * (if (changed && key in oldPinned) -56 else 56).dp.toPx()
            } else if (from != end && end.width > 0 && end.height > 0) {
                val offset = position(from, end, t) - end.topLeft
                translationX = offset.x
                translationY = offset.y
            }
        }
        if (from == null || key !is Long) return moving
        // Меняем ширину самой карточки, чтобы текст и пропорции холста не растягивались.
        return moving.layout { measurable, constraints ->
            val target = constraints.maxWidth
            val width = if (from.width == target.toFloat()) target else {
                (from.width + (target - from.width) * progress.value).roundToInt()
            }
            val card = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(target, card.height) { card.place(0, 0) }
        }
    }

    // LazyVerticalGrid сразу удаляет ушедшие за экран карточки. После измерения
    // новой сетки дорисовываем только их, под сеткой и без доступных действий.
    @Composable
    fun DepartingItems(
        padding: PaddingValues,
        modifier: Modifier,
        content: @Composable (Any) -> Unit
    ) {
        if (!running) return
        SubcomposeLayout(modifier.zIndex(-1f).clipToBounds().clearAndSetSemantics {}) { constraints ->
            val left = padding.calculateLeftPadding(layoutDirection).roundToPx()
            val top = padding.calculateTopPadding().roundToPx()
            val distance = 56.dp.toPx()
            val outgoing = start.mapNotNull { (id, rect) ->
                if (id in destinations) return@mapNotNull null
                val item = subcompose(id) { content(id) }.singleOrNull() ?: return@mapNotNull null
                val size = Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt())
                val shift = if (id is Long && id in pinned && id !in oldPinned) -distance else distance
                Triple(rect, item.measure(size), shift)
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                for ((rect, placeable, shift) in outgoing) {
                    placeable.placeWithLayer(left + rect.left.roundToInt(), top + rect.top.roundToInt()) {
                        alpha = 1f - progress.value
                        translationY = shift * progress.value
                    }
                }
            }
        }
    }
}
