package com.infinitecanvas.board.presentation.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.presentation.canvas.renderer.SelectionOutline
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionContourRenderTest {
    @Test fun `selection fill follows triangle after viewport transform and drag`() {
        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val points = listOf(StrokePoint(0.0, 0.0, 1f),
            StrokePoint(80.0, 0.0, 1f), StrokePoint(0.0, 80.0, 1f))
        SelectionOutline().drawContour(Canvas(bitmap), points,
            ViewportState(offsetX = 10.0, offsetY = 20.0, scale = 2.0), 10.0, 5.0)
        assertTrue(Color.alpha(bitmap.getPixel(50, 50)) > 0)
        assertEquals(0, Color.alpha(bitmap.getPixel(160, 160)))
        assertEquals(0, Color.alpha(bitmap.getPixel(15, 15)))
        bitmap.recycle()
    }
}
