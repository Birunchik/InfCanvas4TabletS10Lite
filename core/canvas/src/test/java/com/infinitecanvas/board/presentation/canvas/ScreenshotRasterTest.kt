package com.infinitecanvas.board.presentation.canvas

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.presentation.canvas.raster.screenshotSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotRasterTest {
    @Test
    fun sameWorldRegionHasSameResolutionWhenZoomedOut() {
        val normal = screenshotSize(IntRect(0, 0, 800, 600), 1.0)
        assertEquals(normal, screenshotSize(IntRect(50, 75, 150, 150), 0.125))
        assertEquals(IntSize(800, 600), normal)
    }

    @Test
    fun keepsScreenResolutionWhenZoomedIn() {
        assertEquals(IntSize(800, 600), screenshotSize(IntRect(0, 0, 800, 600), 8.0))
    }

    @Test
    fun limitsHugeAndPanoramicSelections() {
        val large = screenshotSize(IntRect(0, 0, 2000, 1500), 0.01)
        assertTrue(large.width * large.height <= 12_000_000)
        assertEquals(large.width * 3, large.height * 4)
        val thin = screenshotSize(IntRect(0, 0, 2, 2048), 0.01)
        assertEquals(IntSize(8, 8192), thin)
    }
}
