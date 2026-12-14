package com.infinitecanvas.board.presentation.canvas.raster

import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

internal enum class RasterMode { WORLD, TILES, VECTOR }

internal class RasterCoordinator(
    scope: CoroutineScope,
    worker: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
) {
    // All background geometry access runs on the same serial dispatcher.
    // The UI's mutable geometry remains confined to CanvasRenderState.
    private val paths = StrokeGeometryCache(3072)
    private val pool = RasterBitmapPool(scope)
    val world = BoardRasterCache(scope, worker, pool, paths)
    val tiles = TileRasterCache(scope, pool, worker, paths)
    val drag = SelectionDragBackground(scope, worker, pool, paths)
    val grace = ReleaseGrace()

    fun mode(strokes: List<Stroke>, scale: Double) = when {
        strokes.isEmpty() -> RasterMode.VECTOR
        world.canRasterize(strokes, scale) -> RasterMode.WORLD
        scale < 8.0 -> RasterMode.TILES
        else -> RasterMode.VECTOR
    }

    fun request(
        mode: RasterMode, strokes: List<Stroke>, tree: Quadtree,
        viewport: ViewportState, size: IntSize, transforming: Boolean
    ) {
        // Keep a small overview during a pinch. A reversal can display it immediately
        // instead of queuing a full redraw at every intermediate scale.
        val overview = world.cachedFor(strokes)
        val keepOverview = transforming && mode == RasterMode.TILES && overview != null &&
            overview.bitmap.allocationByteCount <= 12 * 1024 * 1024
        if (mode != RasterMode.WORLD && !keepOverview) world.clear(resetBounds = strokes.isEmpty())
        if (mode != RasterMode.TILES) tiles.clear()
        when (mode) {
            RasterMode.WORLD -> if (!transforming || (overview == null && !world.preparing(strokes))) {
                val scale = if (transforming) viewport.scale * 0.5 else viewport.scale
                world.request(strokes, scale)
            }
            RasterMode.TILES -> tiles.request(strokes, tree, viewport, size.width, size.height)
            RasterMode.VECTOR -> Unit
        }
    }

    fun stats() = pool.stats() + " " + tiles.stats()
}
