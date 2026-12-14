package com.infinitecanvas.board.presentation.canvas.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionOutlineTest {
    @Test
    fun clippedDashesKeepPhaseAndDoNotFillTheInterior() {
        val image = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val outline = SelectionOutline()
        outline.draw(Canvas(image), -16f, 20f, 80f, 116f, 128f, 128f)
        assertEquals(0, image.getPixel(3, 20))
        assertNotEquals(0, image.getPixel(12, 20))
        assertNotEquals(0, image.getPixel(80, 25))
        assertNotEquals(0, image.getPixel(75, 116))
        assertEquals(0, image.getPixel(32, 32))
        image.eraseColor(0)
        outline.draw(Canvas(image), -1e8f, -1e8f, 1e8f, 1e8f, 128f, 128f)
        assertEquals(0, image.getPixel(80, 25))
    }
}
