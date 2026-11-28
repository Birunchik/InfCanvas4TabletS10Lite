package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.runtime.Immutable
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder

/**
 * Выбранный фильтр в боковой панели папок.
 */
sealed interface FolderFilter {
    data object All : FolderFilter
    data object Unassigned : FolderFilter
    // folderName денормализован намеренно: снимок имени не ломает заголовок, даже если папку уже удалили
    data class Custom(val folderId: Long, val folderName: String) : FolderFilter
}

@Immutable
data class HomeUiState(
    val folders: List<Folder> = emptyList(),
    val boards: List<BoardSummary> = emptyList(),
    val selectedFilter: FolderFilter = FolderFilter.All,
    val searchQuery: String = "",
    val sortOrder: BoardSortOrder = BoardSortOrder.UPDATED_AT_DESC,
    // Выделенные доски и папки (multi-select по долгому нажатию), вне разделов диалога.
    val selectedBoardIds: Set<Long> = emptySet(),
    val selectedFolderIds: Set<Long> = emptySet(),
    // Режим выделения: пока true, одиночный клик по доске/папке переключает её
    // выделение, а клик мимо снимает всё и выходит из режима.
    val selectionMode: Boolean = false
)