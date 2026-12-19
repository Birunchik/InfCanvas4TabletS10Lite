package com.infinitecanvas.board.presentation.canvas.raster

import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

private const val PREFETCH_ZOOM = 1.30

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

    private var lastScale = Double.NaN

    fun mode(strokes: List<Stroke>, scale: Double) = when {
        strokes.isEmpty() -> RasterMode.VECTOR
        world.canRasterize(strokes, scale) -> RasterMode.WORLD
        scale < 8.0 -> RasterMode.TILES
        else -> RasterMode.VECTOR
    }

    fun trimInactive(mode: RasterMode) {
        if (mode == RasterMode.WORLD) tiles.clear()
        if (mode == RasterMode.TILES) world.clear(resetBounds = false)
    }

    fun request(
        mode: RasterMode, strokes: List<Stroke>, tree: Quadtree,
        viewport: ViewportState, size: IntSize, transforming: Boolean
    ) {
        // Keep a small overview across nearby pinches. A reversal can display it immediately
        // instead of queuing a full redraw at every intermediate scale.
        val overview = world.cachedFor(strokes)
        val keepOverview = mode == RasterMode.TILES && overview != null &&
            overview.bitmap.allocationByteCount <= 12 * 1024 * 1024
        if (mode != RasterMode.WORLD && !keepOverview) world.clear(resetBounds = strokes.isEmpty())
        // Start warming the first tile level just before crossing the overview
        // threshold. Skip pans, zoom-out and settled frames. No extra cache.
        // Aim at the transition, not a moving prediction that can jump to
        // the next power of two and discard the level needed at handoff.
        val approaching = mode == RasterMode.WORLD && transforming && viewport.scale > lastScale
        val nextScale = if (approaching) world.maxOverviewScale(strokes) else Double.POSITIVE_INFINITY
        lastScale = viewport.scale
        if (nextScale > 0.0 && nextScale < 8.0 && nextScale < viewport.scale * PREFETCH_ZOOM) {
            val factor = nextScale / viewport.scale
            val centerX = size.width * 0.5
            val centerY = size.height * 0.5
            val ahead = ViewportState(
                centerX + (viewport.offsetX - centerX) * factor,
                centerY + (viewport.offsetY - centerY) * factor,
                nextScale
            )
            tiles.request(strokes, tree, ahead, size.width, size.height, transforming = true)
        } else if (mode == RasterMode.WORLD) {
            tiles.park(strokes)
        } else if (mode == RasterMode.VECTOR) {
            tiles.clear()
        }
        when (mode) {
            RasterMode.WORLD -> if (!transforming || (overview == null && !world.preparing(strokes))) {
                val scale = if (transforming) viewport.scale * 0.5 else viewport.scale
                world.request(strokes, scale)
            }
            RasterMode.TILES -> tiles.request(strokes, tree, viewport, size.width, size.height, transforming)
            RasterMode.VECTOR -> Unit
        }
    }

    fun stats() = pool.stats() + " " + tiles.stats()
}
