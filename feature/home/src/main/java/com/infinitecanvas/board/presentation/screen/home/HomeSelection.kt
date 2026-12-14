package com.infinitecanvas.board.presentation.screen.home

internal sealed interface HomeSelection {
    val boardIds: Set<Long> get() = emptySet()
    val folderIds: Set<Long> get() = emptySet()

    data object None : HomeSelection
    data class Boards(override val boardIds: Set<Long>) : HomeSelection {
        init { require(boardIds.isNotEmpty()) }
    }
    data class Folders(override val folderIds: Set<Long>) : HomeSelection {
        init { require(folderIds.isNotEmpty()) }
    }
}
