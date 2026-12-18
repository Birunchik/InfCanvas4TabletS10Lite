package com.infinitecanvas.board

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class OpenBoardUriTest {

    private val board = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Fboard.infcanvas")

    @Test
    fun `content uri from ACTION_VIEW opens the board`() {
        val intent = Intent(Intent.ACTION_VIEW, board)

        assertEquals(board, openBoardUri(intent))
    }

    @Test
    fun `file uri from ACTION_VIEW is accepted`() {
        val file = Uri.parse("file:///sdcard/Download/board.infcanvas")

        assertEquals(file, openBoardUri(Intent(Intent.ACTION_VIEW, file)))
    }

    @Test
    fun `view intent without data is ignored`() {
        assertNull(openBoardUri(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun `launcher and share intents are not treated as opened boards`() {
        assertNull(openBoardUri(Intent(Intent.ACTION_MAIN, board)))
        assertNull(openBoardUri(Intent(Intent.ACTION_SEND, board)))
        assertNull(openBoardUri(null))
    }

    @Test
    fun `non file schemes are ignored`() {
        assertNull(openBoardUri(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/board.infcanvas"))))
    }
}
