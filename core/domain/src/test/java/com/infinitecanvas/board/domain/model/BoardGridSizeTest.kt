package com.infinitecanvas.board.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardGridSizeTest {
    @Test
    fun onlySupportedColumnCountsRestoreAnExplicitGrid() {
        assertNull(AppSettings().boardGrid)
        assertNull(BoardGridSize.fromColumns(0))
        assertNull(BoardGridSize.fromColumns(5))
        for (columns in 2..4) assertEquals(columns, BoardGridSize.fromColumns(columns)?.columns)
    }
}
