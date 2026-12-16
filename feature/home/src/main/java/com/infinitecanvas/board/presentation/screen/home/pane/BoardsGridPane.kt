package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.FolderFilter
import com.infinitecanvas.board.presentation.screen.home.HomeUiState
import com.infinitecanvas.feature.home.R

@Composable
internal fun BoardsGridPane(
    state: HomeUiState,
    onGridSettled: (Set<Long>) -> Unit,
    folderNamesById: Map<Long, String>,
    onOpenDrawer: (() -> Unit)?,
    search: TextFieldState,
    onRequestImport: () -> Unit,
    onSelectSortOrder: (BoardSortOrder) -> Unit,
    boardGrid: BoardGridSize?,
    onSelectGrid: (BoardGridSize) -> Unit,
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
    selectionBar: (@Composable () -> Unit)?,
    snackbarHostState: SnackbarHostState
) {
    val headerTitle = when (val filter = state.selectedFilter) {
        FolderFilter.All -> stringResource(R.string.folder_all_boards)
        FolderFilter.Unassigned -> stringResource(R.string.folder_unassigned)
        is FolderFilter.Custom -> filter.folderName
    }

    Scaffold(
        contentWindowInsets = WindowInsets.systemBarsIgnoringVisibility,
        topBar = {
            BoardsTopBar(
                title = headerTitle,
                selectionBar = selectionBar,
                onOpenDrawer = onOpenDrawer,
                search = search,
                onRequestImport = onRequestImport,
                onCreateBoard = onCreateBoard
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        // Пустой interactionSource + indication=null: клик по фону снимает
        // выделение без тёмной ripple-волны (иначе при каждом снятии была рябь).
        val backgroundInteraction = remember { MutableInteractionSource() }
        BoxWithConstraints(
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
            val filter = state.selectedFilter
            val sectionId = if (filter is FolderFilter.Custom) filter.folderId else filter
            SectionTransition(sectionId, state, 24.dp, Modifier.fillMaxSize()) { section ->
                if (section.boards.isEmpty()) {
                    EmptyBoardsContent(
                        searchQuery = section.searchQuery,
                        filter = section.selectedFilter,
                    )
                } else {
                    BoardsGrid(
                        boards = section.boards,
                        onGridSettled = onGridSettled,
                        filter = section.selectedFilter,
                        searchQuery = section.searchQuery,
                        boardGrid = boardGrid ?: if (maxWidth < 800.dp) BoardGridSize.TWO else BoardGridSize.THREE,
                        onSelectGrid = onSelectGrid,
                        compact = maxWidth < 520.dp,
                        sortOrder = section.sortOrder,
                        onSelectSortOrder = onSelectSortOrder,
                        folderNamesById = folderNamesById,
                        showFolderLabel = section.selectedFilter is FolderFilter.All,
                        selectedBoardIds = section.selectedBoardIds,
                        selectionMode = section.selectedBoardIds.isNotEmpty(),
                        contentPadding = PaddingValues(
                            horizontal = 16.dp, vertical = 12.dp
                        ),
                        onOpenBoard = { id ->
                            if (section.selectedFolderIds.isNotEmpty()) onClearSelection()
                            onOpenBoard(id)
                        },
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
