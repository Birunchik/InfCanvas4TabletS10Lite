package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.FolderFilter
import com.infinitecanvas.board.presentation.screen.home.HomeUiState

/**
 * Правая (контентная) панель экрана досок: TopAppBar + поиск + FAB + грид.
 *
 * Про инсеты: см. прежний вариант. Здесь добавлены:
 *  - поиск — отдельный диалог поверх, а не поле в TopAppBar (по требованию);
 *  - сортировка и настройки — иконки в TopAppBar;
 *  - multi-select: при выделенных досках FAB становится «Удалить выбранные».
 */
@Composable
internal fun BoardsGridPane(
    state: HomeUiState,
    folderNamesById: Map<Long, String>,
    onOpenDrawer: (() -> Unit)?,
    onRequestSearch: () -> Unit,
    onRequestImport: () -> Unit,
    onSelectSortOrder: (BoardSortOrder) -> Unit,
    onRequestSettings: () -> Unit,
    onCreateBoard: () -> Unit,
    onOpenBoard: (Long) -> Unit,
    onToggleBoardSelection: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onRequestRenameBoard: (BoardSummary) -> Unit,
    onRequestMoveBoard: (BoardSummary) -> Unit,
    onRequestShareBoard: (BoardSummary) -> Unit,
    onRequestExportBoard: (BoardSummary) -> Unit,
    onRequestPinBoard: (BoardSummary) -> Unit,
    onDeleteBoard: (BoardSummary) -> Unit,
    onMoveSelectedBoards: () -> Unit,
    onPinSelectedBoards: () -> Unit,
    onDeleteSelectedBoards: () -> Unit,
    snackbarHostState: SnackbarHostState
) {
    val headerTitle = when (val filter = state.selectedFilter) {
        FolderFilter.All -> stringResource(R.string.folder_all_boards)
        FolderFilter.Unassigned -> stringResource(R.string.folder_unassigned)
        is FolderFilter.Custom -> filter.folderName
    }

    Scaffold(
        contentWindowInsets = WindowInsets.systemBars,
        topBar = {
            BoardsTopBar(
                title = headerTitle,
                sortOrder = state.sortOrder,
                onOpenDrawer = onOpenDrawer,
                onRequestSearch = onRequestSearch,
                onRequestImport = onRequestImport,
                onSelectSortOrder = onSelectSortOrder,
                onRequestSettings = onRequestSettings
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (state.selectedBoardIds.isNotEmpty()) {
                // Панель действий при multi-select. Порядок по требованию:
                // «перенести», «закрепить», затем внизу «удалить».
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExtendedFloatingActionButton(
                        onClick = onMoveSelectedBoards,
                        icon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_move_selected)) }
                    )
                    ExtendedFloatingActionButton(
                        onClick = onPinSelectedBoards,
                        icon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_pin_selected)) }
                    )
                    ExtendedFloatingActionButton(
                        onClick = onDeleteSelectedBoards,
                        icon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_delete_selected)) }
                    )
                }
            } else {
                ExtendedFloatingActionButton(
                    onClick = onCreateBoard,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.action_new_board)) }
                )
            }
        }
    ) { innerPadding ->
        // Пустой interactionSource + indication=null: клик по фону снимает
        // выделение без тёмной ripple-волны (иначе при каждом снятии была рябь).
        val backgroundInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .clickable(
                    interactionSource = backgroundInteraction,
                    indication = null,
                    enabled = state.selectionMode,
                    onClick = onClearSelection
                )
        ) {
            if (state.boards.isEmpty()) {
                EmptyBoardsContent(
                    searchQuery = state.searchQuery,
                    filter = state.selectedFilter,
                )
            } else {
                BoardsGrid(
                    boards = state.boards,
                    folderNamesById = folderNamesById,
                    showFolderLabel = state.selectedFilter is FolderFilter.All,
                    selectedBoardIds = state.selectedBoardIds,
                    selectionMode = state.selectionMode,
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = 88.dp
                    ),
                    onOpenBoard = onOpenBoard,
                    onToggleSelection = onToggleBoardSelection,
                    onRequestRename = onRequestRenameBoard,
                    onRequestMove = onRequestMoveBoard,
                    onRequestShare = onRequestShareBoard,
                    onRequestExport = onRequestExportBoard,
                    onRequestPin = onRequestPinBoard,
                    onDelete = onDeleteBoard
                )
            }
        }
    }
}

@Composable
private fun EmptyBoardsContent(
    searchQuery: String,
    filter: FolderFilter
) {
    when {
        searchQuery.isNotBlank() -> EmptyState(
            titleRes = R.string.empty_search_title,
            subtitleRes = R.string.empty_search_subtitle
        )
        filter is FolderFilter.Custom -> EmptyState(
            titleRes = R.string.empty_folder_title,
            subtitleRes = R.string.empty_boards_subtitle
        )
        else -> EmptyState(
            titleRes = R.string.empty_boards_title,
            subtitleRes = R.string.empty_boards_subtitle
        )
    }
}
