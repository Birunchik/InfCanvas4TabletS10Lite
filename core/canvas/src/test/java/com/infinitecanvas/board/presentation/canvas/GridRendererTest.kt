package com.infinitecanvas.board.presentation.canvas

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.presentation.canvas.renderer.GridLines
import com.infinitecanvas.board.presentation.canvas.renderer.drawBatchedWorldGrid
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
class GridRendererTest {
    @Test
    fun gridStaysAnchoredAcrossNegativeCoordinatesAndExtremeZoom() {
        val lines = GridLines()
        for (zoom in listOf(1.0, .00001, 2.0)) {
            val viewport = ViewportState(60.5, 80.5, zoom)
            val image = ImageBitmap(130, 300)
            CanvasDrawScope().draw(
                Density(1f), LayoutDirection.Ltr, Canvas(image), Size(130f, 300f)
            ) {
                drawBatchedWorldGrid(
                    viewport, viewport.screenToWorldX(0f), viewport.screenToWorldY(0f),
                    viewport.screenToWorldX(size.width), viewport.screenToWorldY(size.height),
                    size.width, size.height, Color.Black, lines
                )
            }
            val bitmap = image.asAndroidBitmap()
            assertNotEquals(0, bitmap.getPixel(60, 12))
            assertNotEquals(0, bitmap.getPixel(27, 80))
            if (zoom == 1.0) assertNotEquals(0, bitmap.getPixel(10, 12))
            if (zoom == 2.0) assertEquals(0, bitmap.getPixel(10, 12))
        }
    }
}
