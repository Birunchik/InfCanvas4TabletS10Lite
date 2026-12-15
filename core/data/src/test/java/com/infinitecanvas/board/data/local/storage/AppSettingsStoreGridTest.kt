package com.infinitecanvas.board.data.local.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.infinitecanvas.board.domain.model.BoardGridSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class AppSettingsStoreGridTest {
    @Test
    fun gridChoiceSurvivesReopeningSettings() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AppSettingsStoreImpl(context)
        store.setScribbleEraseEnabled(false)
        store.setBoardGrid(BoardGridSize.FOUR)
        val restored = AppSettingsStoreImpl(context).settings.first()
        assertEquals(BoardGridSize.FOUR, restored.boardGrid)
        assertEquals(false, restored.scribbleEraseEnabled)
    }
}
