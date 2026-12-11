package com.infinitecanvas.board.presentation.canvas

import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.testing.BrushFixtures
import com.infinitecanvas.board.testing.StrokeRealFixtures
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Контекст сцены для замеров (ScenePerfLog.kt): строка должна однозначно говорить,
 * какой режим рисования и на каком масштабе/плотности дал цифры `gfxinfo`.
 */
class ScenePerfLogTest {

    private fun dot(id: Long, x: Double, y: Double): Stroke =
        StrokeRealFixtures.withExplicitBounds(
            id = id,
            points = listOf(StrokePoint(x, y, 0.5f)),
            brush = BrushFixtures.brush(BrushType.BALLPOINT),
            bounds = WorldBounds(x - 5.0, y - 5.0, x + 5.0, y + 5.0)
        )

    @Test
    fun `lod line carries scale, density and raster mode`() {
        assertEquals(
            "scale=0.312 visible=2871 selected=2 dragging=false raster=true screen=false " +
                "lod=2048 screenPx=none dragRaster=false grace=false mode=lod",
            formatScenePerfLine(
                scale = 0.312,
                visibleStrokes = 2871,
                selectedStrokes = 2,
                dragging = false,
                rasterAllowed = true,
                screenRasterAllowed = false,
                lodWidthPx = 2048,
                screenWidthPx = null,
                dragRasterReady = false,
                graceActive = false
            )
        )
    }

    @Test
    fun `drag mode takes precedence over lod`() {
        assertEquals(
            "scale=1.000 visible=120 selected=17 dragging=true raster=false screen=false " +
                "lod=none screenPx=none dragRaster=true grace=false mode=drag-raster",
            formatScenePerfLine(
                scale = 1.0,
                visibleStrokes = 120,
                selectedStrokes = 17,
                dragging = true,
                rasterAllowed = false,
                screenRasterAllowed = false,
                lodWidthPx = null,
                screenWidthPx = null,
                dragRasterReady = true,
                graceActive = false
            )
        )
        assertEquals(
            "scale=1.000 visible=120 selected=17 dragging=true raster=false screen=false " +
                "lod=none screenPx=none dragRaster=false grace=false mode=drag-vector",
            formatScenePerfLine(
                scale = 1.0,
                visibleStrokes = 120,
                selectedStrokes = 17,
                dragging = true,
                rasterAllowed = false,
                screenRasterAllowed = false,
                lodWidthPx = null,
                screenWidthPx = null,
                dragRasterReady = false,
                graceActive = false
            )
        )
    }

    @Test
    fun `screen raster and grace modes are distinguishable`() {
        assertEquals(
            "scale=0.700 visible=600 selected=0 dragging=false raster=false screen=true " +
                "lod=none screenPx=1728 dragRaster=false grace=false mode=screen-raster",
            formatScenePerfLine(0.7, 600, 0, false, false, true, null, 1728, false, false)
        )
        assertEquals(
            "scale=0.250 visible=5000 selected=0 dragging=false raster=true screen=false " +
                "lod=none screenPx=none dragRaster=false grace=true mode=grace",
            formatScenePerfLine(0.25, 5000, 0, false, true, false, null, null, false, true)
        )
        assertEquals(
            "scale=1.500 visible=40 selected=0 dragging=false raster=false screen=false " +
                "lod=none screenPx=none dragRaster=false grace=false mode=vector",
            formatScenePerfLine(1.5, 40, 0, false, false, false, null, null, false, false)
        )
    }

    @Test
    fun `raster-pending is distinct from vector`() {
        assertEquals(
            "scale=0.365 visible=1500 selected=0 dragging=false raster=true screen=false " +
                "lod=none screenPx=none dragRaster=false grace=false mode=raster-pending",
            formatScenePerfLine(0.365, 1500, 0, false, true, false, null, null, false, false)
        )
    }

    @Test
    fun `countVisibleStrokes follows the viewport`() {
        val strokes = listOf(dot(1, 10.0, 10.0), dot(2, 200.0, 200.0))
        val tree = Quadtree.build(strokes)
        val buffer = ArrayList<Stroke>()

        assertEquals(
            2,
            countVisibleStrokes(tree, ViewportState(), widthPx = 320, heightPx = 240, buffer = buffer)
        )
        assertEquals(
            0,
            countVisibleStrokes(
                tree,
                ViewportState(offsetX = 1000.0, offsetY = 1000.0),
                widthPx = 320,
                heightPx = 240,
                buffer = buffer
            )
        )
    }
}
