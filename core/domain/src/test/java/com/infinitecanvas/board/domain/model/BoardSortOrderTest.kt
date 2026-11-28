package com.infinitecanvas.board.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BoardSortOrderTest {

    private fun board(
        id: Long,
        title: String,
        updatedAt: Long,
        isPinned: Boolean = false
    ) = BoardSummary(
        id = id,
        folderId = null,
        title = title,
        updatedAt = updatedAt,
        thumbnailPath = null,
        strokesCount = 0,
        isPinned = isPinned
    )

    @Test
    fun `updated desc sorts newest first`() {
        val list = listOf(
            board(1, "A", 100),
            board(2, "B", 300),
            board(3, "C", 200),
        )
        val sorted = list.sortedForDisplay(BoardSortOrder.UPDATED_AT_DESC)
        assertThat(sorted.map { it.id }).containsExactly(2L, 3L, 1L).inOrder()
    }

    @Test
    fun `updated asc sorts oldest first`() {
        val list = listOf(
            board(1, "A", 300),
            board(2, "B", 100),
        )
        val sorted = list.sortedForDisplay(BoardSortOrder.UPDATED_AT_ASC)
        assertThat(sorted.map { it.id }).containsExactly(2L, 1L).inOrder()
    }

    @Test
    fun `title sort is case-insensitive`() {
        val list = listOf(
            board(1, "banana", 0),
            board(2, "Apple", 0),
            board(3, "cherry", 0),
        )
        val sorted = list.sortedForDisplay(BoardSortOrder.TITLE_ASC)
        assertThat(sorted.map { it.title }).containsExactly("Apple", "banana", "cherry").inOrder()

        val desc = list.sortedForDisplay(BoardSortOrder.TITLE_DESC)
        assertThat(desc.map { it.title }).containsExactly("cherry", "banana", "Apple").inOrder()
    }

    @Test
    fun `pinned boards always come first regardless of order`() {
        val list = listOf(
            board(1, "A", 300, isPinned = false),
            board(2, "B", 100, isPinned = true),
            board(3, "C", 200, isPinned = false),
        )
        // При любой сортировке закреплённая доска (id=2) первая,
        // а внутри обычных сохраняется выбранный порядок.
        val byUpdated = list.sortedForDisplay(BoardSortOrder.UPDATED_AT_DESC)
        assertThat(byUpdated.map { it.id }).containsExactly(2L, 1L, 3L).inOrder()

        val byTitle = list.sortedForDisplay(BoardSortOrder.TITLE_ASC)
        assertThat(byTitle.map { it.id }).containsExactly(2L, 1L, 3L).inOrder()
    }

    @Test
    fun `pinned group internal order follows chosen sort`() {
        val list = listOf(
            board(1, "A", 100, isPinned = true),
            board(2, "B", 300, isPinned = true),
            board(3, "C", 200, isPinned = false),
        )
        // Оба закреплённых впереди, внутри группы — по дате desc (B=300, A=100).
        val sorted = list.sortedForDisplay(BoardSortOrder.UPDATED_AT_DESC)
        assertThat(sorted.map { it.id }).containsExactly(2L, 1L, 3L).inOrder()
    }
}
