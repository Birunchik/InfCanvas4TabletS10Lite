package com.infinitecanvas.board.presentation.canvas

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.raster.RasterBitmapPool
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
import com.infinitecanvas.board.presentation.canvas.raster.TileRasterCache
import com.infinitecanvas.board.testing.BrushFixtures
import com.infinitecanvas.board.testing.StrokeRealFixtures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TileRasterCacheTest {
    private val worker = StandardTestDispatcher()
    private val pool = RasterBitmapPool()
    private val tiles = TileRasterCache(CoroutineScope(Dispatchers.Unconfined), pool, worker)

    @Test
    fun emptySceneUsesVectorAtAnyZoom() {
        val coordinator = RasterCoordinator(CoroutineScope(worker))
        for (scale in listOf(0.1, 1.0, 10.0)) {
            assertEquals(RasterMode.VECTOR, coordinator.mode(emptyList(), scale))
        }
    }

    private fun dot(id: Long, x: Double, y: Double): Stroke = StrokeRealFixtures.withExplicitBounds(
        id = id,
        points = listOf(StrokePoint(x, y, 0.5f)),
        brush = BrushFixtures.brush(BrushType.BALLPOINT),
        bounds = WorldBounds(x - 5.0, y - 5.0, x + 5.0, y + 5.0)
    )

    private fun hasInk(bitmap: Bitmap, cx: Int, cy: Int, radius: Int = 6): Boolean {
        for (y in (cy - radius)..(cy + radius)) {
            if (y < 0 || y >= bitmap.height) continue
            for (x in (cx - radius)..(cx + radius)) {
                if (x < 0 || x >= bitmap.width) continue
                if (bitmap.getPixel(x, y) ushr 24 != 0) return true
            }
        }
        return false
    }

    private fun draw(viewport: ViewportState, width: Int = 1024, height: Int = 256): Bitmap {
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())
        ) { tiles.draw(this, viewport, StrokeGeometryCache()) }
        return image.asAndroidBitmap()
    }

    @Test
    fun parkedTilesReturnWithoutRenderingAndRejectSubsequentEdits() {
        val original = listOf(dot(1, 50.0, 40.0))
        val tree = Quadtree.build(original)
        val camera = ViewportState()
        tiles.request(original, tree, camera, 512, 256)
        worker.scheduler.advanceUntilIdle()
        val before = pool.stats()
        tiles.park(original)
        assertFalse(tiles.matches(original, camera, 512, 256))
        assertFalse(tiles.ready)
        tiles.request(original, tree, camera, 512, 256)
        assertTrue(tiles.ready)
        worker.scheduler.advanceUntilIdle()
        assertEquals(before, pool.stats())
        assertTrue(hasInk(draw(camera, 512), 50, 40))

        tiles.park(original)
        val edited = listOf(dot(1, 100.0, 40.0))
        tiles.request(edited, Quadtree.build(edited), camera, 512, 256)
        assertFalse(tiles.ready)
        worker.scheduler.advanceUntilIdle()
        val frame = draw(camera, 512)
        assertFalse(hasInk(frame, 50, 40))
        assertTrue(hasInk(frame, 100, 40))
        tiles.park(edited)
        tiles.park(original)
        assertEquals(0, tiles.count)
    }

    @Test
    fun parkingDiscardsInFlightWorkAndBoundsTheIdleSet() {
        val strokes = List(16) { dot(it.toLong(), (it % 4) * 512.0 + 50, (it / 4) * 512.0 + 40) }
        val tree = Quadtree.build(strokes)
        val camera = ViewportState()
        tiles.request(strokes, tree, camera, 2048, 2048)
        tiles.park(strokes)
        worker.scheduler.advanceUntilIdle()
        assertEquals(0, tiles.count)

        tiles.request(strokes, tree, camera, 2048, 2048)
        worker.scheduler.advanceUntilIdle()
        assertEquals(16, tiles.count)
        tiles.park(strokes)
        assertEquals(12, tiles.count)
        tiles.clear()
        assertEquals(0, tiles.count)
    }

    @Test
    fun pinchReusesTilesInsideSameRangeThenRefinesAtRest() {
        val strokes = listOf(dot(1, 50.0, 40.0))
        val tree = Quadtree.build(strokes)
        val initial = ViewportState(scale = 1.1)
        val next = ViewportState(scale = 1.8)
        tiles.request(strokes, tree, initial, 256, 256, transforming = true)
        worker.scheduler.advanceUntilIdle()
        val stats = tiles.stats()
        tiles.request(strokes, tree, next, 256, 256, transforming = true)
        assertTrue(tiles.matches(strokes, next, 256, 256))
        assertTrue(tiles.ready)
        assertEquals(stats, tiles.stats())
        assertTrue(hasInk(draw(next, 256), 90, 72))
        tiles.request(strokes, tree, next, 256, 256)
        assertFalse(tiles.ready)
        worker.scheduler.advanceUntilIdle()
        assertTrue(hasInk(draw(next, 256), 90, 72))
    }

    @Test
    fun prefetchOnlyApproachingTileModeAndReleaseOnSettle() {
        val coordinator = RasterCoordinator(CoroutineScope(worker), worker)
        val strokes = listOf(dot(1, 50.0, 40.0), dot(2, 5050.0, 40.0))
        val tree = Quadtree.build(strokes)
        fun request(scale: Double, moving: Boolean = true) {
            assertEquals(RasterMode.WORLD, coordinator.mode(strokes, scale))
            coordinator.request(
                RasterMode.WORLD, strokes, tree, ViewportState(scale = scale),
                IntSize(512, 512), moving
            )
        }
        request(.7)
        assertEquals(0, coordinator.tiles.count)
        // The overview ends at ~0.94. Start warming before the last 15%
        // and keep the first tile level even when the prediction exceeds 1.
        request(.76)
        assertTrue(coordinator.tiles.count > 0)
        val firstPlan = coordinator.tiles.stats()
        request(.88)
        assertEquals(firstPlan, coordinator.tiles.stats())
        request(.86)
        assertEquals(0, coordinator.tiles.count)
        request(.88)
        assertTrue(coordinator.tiles.count > 0)
        request(.88, moving = false)
        assertEquals(0, coordinator.tiles.count)
    }

    @Test
    fun reversingAcrossZoomBoundaryKeepsLevelUntilGestureEnds() {
        val strokes = listOf(dot(1, 50.0, 40.0))
        val tree = Quadtree.build(strokes)
        val initial = ViewportState(scale = 1.95)
        tiles.request(strokes, tree, initial, 256, 256, transforming = true)
        worker.scheduler.advanceUntilIdle()
        val stats = tiles.stats()
        for (scale in listOf(2.05, 1.98, 2.1)) {
            val camera = ViewportState(scale = scale)
            tiles.request(strokes, tree, camera, 256, 256, transforming = true)
            assertTrue(tiles.covered)
            assertEquals(stats, tiles.stats())
        }
        tiles.request(strokes, tree, ViewportState(scale = 2.1), 256, 256)
        assertFalse(tiles.ready)
        assertTrue(tiles.covered)
        worker.scheduler.advanceUntilIdle()
        assertTrue(tiles.ready)
    }

    @Test
    fun vectorAndBitmapAgreeAcrossSeamWithPanAndZoom() {
        val strokes = listOf(dot(1, 0.0, 40.0), dot(2, 256.0, 40.0))
        val viewport = ViewportState(200.0, 20.0, 2.0)
        tiles.request(strokes, Quadtree.build(strokes), viewport, 1024, 256)
        assertFalse(tiles.ready)
        val pending = draw(viewport)
        worker.scheduler.advanceUntilIdle()
        assertTrue(tiles.ready)
        for (frame in listOf(pending, draw(viewport))) {
            for (x in listOf(200, 712)) {
                assertTrue(hasInk(frame, x - 1, 100, 0))
                assertTrue(hasInk(frame, x, 100, 0))
            }
        }
    }

    @Test
    fun moveEraseUndoAndPanReuseUnchangedTiles() {
        val a = dot(1, 50.0, 50.0)
        val b = dot(2, 600.0, 50.0)
        val viewport = ViewportState()
        fun request(strokes: List<Stroke>) {
            tiles.request(strokes, Quadtree.build(strokes), viewport, 1024, 256)
            worker.scheduler.advanceUntilIdle()
        }
        request(listOf(a, b))
        request(listOf(dot(1, 150.0, 50.0), b))
        assertTrue(pool.stats().contains("generated=3 "))
        val moved = draw(viewport)
        assertFalse(hasInk(moved, 50, 50))
        assertTrue(hasInk(moved, 150, 50))
        request(listOf(b))
        assertFalse(hasInk(draw(viewport), 150, 50))
        val restored = listOf(a, b)
        request(restored)
        assertTrue(hasInk(draw(viewport), 50, 50))
        val pan = ViewportState(-100.0)
        tiles.request(restored, Quadtree.build(restored), pan, 1024, 256)
        assertTrue(tiles.ready)
        assertTrue(hasInk(draw(pan), 500, 50))
    }

    @Test
    fun staleWorkerCannotPublishAfterMoveOrClear() {
        val viewport = ViewportState()
        fun request(x: Double) {
            val list = listOf(dot(1, x, 50.0))
            tiles.request(list, Quadtree.build(list), viewport, 1024, 256)
        }
        request(50.0)
        request(650.0)
        worker.scheduler.advanceUntilIdle()
        assertTrue(tiles.ready)
        assertFalse(hasInk(draw(viewport), 50, 50))
        assertTrue(hasInk(draw(viewport), 650, 50))
        request(70.0)
        tiles.clear()
        worker.scheduler.advanceUntilIdle()
        assertEquals(0, tiles.count)
        assertFalse(tiles.ready)
    }

    @Test
    fun largeScreenKeepsWorldMappingAndLruBounded() {
        val strokes = listOf(dot(1, 2400.0, 1500.0))
        val tree = Quadtree.build(strokes)
        val viewport = ViewportState()
        tiles.request(strokes, tree, viewport, 2560, 1600)
        worker.scheduler.advanceUntilIdle()
        assertTrue(hasInk(draw(viewport, 2560, 1600), 2400, 1500))
        repeat(30) {
            tiles.request(strokes, tree, ViewportState(-it * 700.0), 4096, 3000)
            worker.scheduler.advanceUntilIdle()
            assertTrue(tiles.count <= 56)
        }
    }

    @Test
    fun poolReusesMatchingBuffersAndEvictsMismatchedOnesWithinBudget() {
        val small = RasterBitmapPool(limit = 8192)
        val first = small.acquire(32, 32)
        small.release(first)
        assertSame(first, small.acquire(32, 32))
        small.release(first)
        val other = small.acquire(64, 32)
        assertNotSame(first, other)
        assertThrows(IllegalStateException::class.java) { small.acquire(1, 1) }
    }

    @Test
    fun negativeParentCoversChildUntilSharperTileArrives() {
        val strokes = listOf(dot(1, -60.0, -40.0))
        val tree = Quadtree.build(strokes)
        tiles.request(strokes, tree, ViewportState(200.0, 120.0, 1.0), 1024, 256)
        worker.scheduler.advanceUntilIdle()
        val zoom = ViewportState(200.0, 120.0, 2.0)
        tiles.request(strokes, tree, zoom, 1024, 256)
        assertFalse(tiles.ready)
        assertTrue(hasInk(draw(zoom), 80, 40))
        worker.scheduler.advanceUntilIdle()
        assertTrue(tiles.ready)
        assertTrue(hasInk(draw(zoom), 80, 40))
    }

    @Test
    fun editingOffscreenInvalidatesEveryRetainedLevel() {
        val before = listOf(dot(1, 50.0, 40.0))
        val after = listOf(dot(1, 120.0, 40.0))
        val levels = listOf(ViewportState(), ViewportState(scale = 2.0))
        fun request(strokes: List<Stroke>, camera: ViewportState) {
            tiles.request(strokes, Quadtree.build(strokes), camera, 1024, 256)
            worker.scheduler.advanceUntilIdle()
        }
        for (camera in levels) request(before, camera)
        request(after, ViewportState(-3000.0))
        for (camera in levels) {
            request(after, camera)
            val frame = draw(camera)
            val scale = camera.scale.toInt()
            assertFalse(hasInk(frame, 50 * scale, 40 * scale))
            assertTrue(hasInk(frame, 120 * scale, 40 * scale))
        }
    }
}
