package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.runtime.Immutable
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder

/**
 * Выбранный фильтр в боковой панели папок.
 */
internal sealed interface FolderFilter {
    data object All : FolderFilter
    data object Unassigned : FolderFilter
    // folderName денормализован намеренно: снимок имени не ломает заголовок, даже если папку уже удалили
    data class Custom(val folderId: Long, val folderName: String) : FolderFilter
}

@Immutable
internal data class HomeUiState(
    val folders: List<Folder> = emptyList(),
    val boards: List<BoardSummary> = emptyList(),
    val pinnedIds: Set<Long> = emptySet(),
    val selectedFilter: FolderFilter = FolderFilter.All,
    val searchQuery: String = "",
    val sortOrder: BoardSortOrder = BoardSortOrder.UPDATED_AT_DESC,
    val selection: HomeSelection = HomeSelection.None
) {
    val selectedBoardIds get() = selection.boardIds
    val canPin get() = selectedBoardIds.any { it !in pinnedIds }
    val canUnpin get() = selectedBoardIds.any { it in pinnedIds }
    val selectedFolderIds get() = selection.folderIds
    val selectionMode get() = selection != HomeSelection.None
}
