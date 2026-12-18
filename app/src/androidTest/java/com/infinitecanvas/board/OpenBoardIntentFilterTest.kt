package com.infinitecanvas.board

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenBoardIntentFilterTest {
    private val board = Uri.parse(
        "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fboard.infcanvas"
    )

    private fun offeredFor(uri: Uri, mime: String?): Boolean {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        return app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.name == MainActivity::class.java.name }
    }

    @Test
    fun matchesDownloadsWithHiddenFilename() {
        val download = Uri.parse("content://downloads/public_downloads/42")
        assertTrue(offeredFor(download, "application/octet-stream"))
        assertTrue(offeredFor(download, "application/x-infcanvas"))
    }

    @Test
    fun matchesBoardSuffixWithMissingOrArchiveMime() {
        assertTrue(offeredFor(board, null))
        assertTrue(offeredFor(Uri.parse("content://files/notes.v2.infcanvas"), "application/zip"))
        assertTrue(offeredFor(Uri.parse("file:///sdcard/notes.infcanvas"), null))
    }

    @Test
    fun excludesUnrelatedDocumentsAndWebLinks() {
        assertFalse(offeredFor(Uri.parse("content://files/notes.pdf"), "application/pdf"))
        assertFalse(offeredFor(Uri.parse("content://files/notes.infcanvas.zip"), "application/zip"))
        assertFalse(offeredFor(Uri.parse("https://example.com/notes.infcanvas"), "application/x-infcanvas"))
    }
}
