package com.infinitecanvas.board.testing

import com.infinitecanvas.board.domain.model.BoardGridSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeAppSettingsStoreTest {
    @Test
    fun gridUpdatesStayIndependentOfDrawingSettings() = runTest {
        val store = FakeAppSettingsStore()
        store.setBoardGrid(BoardGridSize.TWO)
        store.setAirSelectDeleteEnabled(false)
        assertEquals(BoardGridSize.TWO, store.settings.first().boardGrid)
    }
}
