package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.infinitecanvas.board.domain.model.BoardGridSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.DragSelection
import com.infinitecanvas.board.presentation.screen.home.FolderFilter
import com.infinitecanvas.board.presentation.screen.home.card.BoardPreviewCard
import com.infinitecanvas.board.presentation.screen.home.dragSelection
import com.infinitecanvas.feature.home.R

@Composable
internal fun BoardsGrid(
    boards: List<BoardSummary>,
    onGridSettled: (Set<Long>) -> Unit,
    filter: FolderFilter,
    searchQuery: String,
    boardGrid: BoardGridSize,
    onSelectGrid: (BoardGridSize) -> Unit,
    compact: Boolean,
    sortOrder: BoardSortOrder,
    onSelectSortOrder: (BoardSortOrder) -> Unit,
    folderNamesById: Map<Long, String>,
    showFolderLabel: Boolean,
    selectedBoardIds: Set<Long>,
    selectionMode: Boolean,
    contentPadding: PaddingValues,
    onOpenBoard: (Long) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onRequestRename: (BoardSummary) -> Unit,
    onRequestMove: (BoardSummary) -> Unit,
    onRequestShare: (BoardSummary) -> Unit,
    onRequestExport: (BoardSummary) -> Unit,
    onRequestPin: (BoardSummary) -> Unit,
    onDelete: (BoardSummary) -> Unit
) {
    val grid = rememberLazyGridState()
    val layoutDirection = LocalLayoutDirection.current
    val drag = remember(boards, boardGrid, contentPadding, layoutDirection) { DragSelection() }
    // Домен уже отсортировал закреплённые первыми. Заголовки не участвуют в свайпе.
    val pinnedIds = remember(boards) { boards.takeWhile { it.isPinned }.mapTo(mutableSetOf()) { it.id } }
    val pinned = pinnedIds.size
    val indicesById = remember(boards) { boards.indices.associateBy { boards[it].id } }
    val motion = rememberBoardGridMotion(
        grid, boardGrid, sortOrder, indicesById, pinnedIds, filter, searchQuery, onGridSettled
    )
    val card: @Composable (Int, Modifier) -> Unit = { index, modifier ->
        val board = boards[index]
        val folderLabel = if (showFolderLabel) {
            board.folderId?.let { folderNamesById[it] }
        } else {
            null
        }
        BoardPreviewCard(
            modifier = if (motion.running) modifier.background(MaterialTheme.colorScheme.background) else modifier,
            board = board,
            folderName = folderLabel,
            isSelected = board.id in selectedBoardIds,
            selectionMode = selectionMode,
            onOpenBoard = { onOpenBoard(board.id) },
            onToggleSelection = { onToggleSelection(board.id) },
            onLongPress = {
                drag.start(index) { onToggleSelection(boards[it].id) }
            },
            onRequestRename = { onRequestRename(board) },
            onRequestMove = { onRequestMove(board) },
            onRequestShare = { onRequestShare(board) },
            onRequestExport = { onRequestExport(board) },
            onRequestPin = { onRequestPin(board) },
            onRequestDelete = { onDelete(board) }
        )
    }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(boardGrid.columns),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().dragSelection(drag, grid) { position ->
                val layout = grid.layoutInfo
                val x = position.x - contentPadding.calculateLeftPadding(layoutDirection).toPx()
                val y = position.y + layout.viewportStartOffset
                layout.visibleItemsInfo.firstOrNull {
                    x >= it.offset.x && x < it.offset.x + it.size.width &&
                        y >= it.offset.y && y < it.offset.y + it.size.height
                }?.key?.let { indicesById[it] }
            }
        ) {
            val starts = if (pinned in 1 until boards.size) listOf(0, pinned) else listOf(0)
            for (start in starts) {
                val isPinned = start == 0 && pinned > 0
                val end = if (isPinned) pinned else boards.size
                val headerKey = if (start == 0) "main" else "others"
                item(key = headerKey, span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        motion.item(headerKey).fillMaxWidth().padding(start = 6.dp, top = if (start == 0) 0.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (start != 0 || motion.showPinnedTitle) {
                            val label = if (start == 0) motion.pinnedTitle() else Modifier
                            SectionTitle(start == 0, compact, label.weight(1f))
                        } else Spacer(Modifier.weight(1f))
                        if (start == 0) {
                            BoardSortMenu(sortOrder, compact, onSelectSortOrder)
                            BoardGridMenu(boardGrid, onSelectGrid)
                        }
                    }
                }
                items(
                    count = end - start,
                    key = { boards[start + it].id },
                    contentType = { "board_card" }
                ) { offset ->
                    val index = start + offset
                    card(index, motion.item(boards[index].id))
                }
            }
        }
        motion.DepartingItems(contentPadding, Modifier.matchParentSize()) { id ->
            when (id) {
                "others" -> SectionTitle(false, compact, Modifier.padding(start = 6.dp, top = 16.dp))
                is Long -> indicesById[id]?.let { card(it, Modifier) }
            }
        }
    }
}

@Composable
private fun SectionTitle(pinned: Boolean, compact: Boolean, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (pinned) Icons.Outlined.PushPin else Icons.Outlined.Layers, null, Modifier.size(21.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(if (pinned) R.string.pinned_boards else R.string.other_boards),
            fontWeight = FontWeight.Bold, fontSize = if (compact) 16.sp else 20.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}
