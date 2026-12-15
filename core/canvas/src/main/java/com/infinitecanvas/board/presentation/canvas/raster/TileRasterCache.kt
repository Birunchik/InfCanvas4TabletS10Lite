package com.infinitecanvas.board.presentation.canvas.raster

import android.graphics.Bitmap
import android.os.Trace
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.SCENE_PERF_TAG
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.renderer.drawStrokeLayers
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EDGE = 512
private const val BLEED = 2
private const val SIDE = EDGE + 2 * BLEED
private const val MAX_TILES = 56
// 12 x 516 x 516 ARGB pixels, just over 12 MiB in the shared raster budget.
private const val IDLE_TILES = 12

/** Adjacent tiles share a rounded clip edge. The bitmap extends beyond it for filtering. */
private data class TileKey(val level: Int, val x: Long, val y: Long) {
    val density = 2.0.pow(level)
    val left = x * EDGE.toDouble() / density
    val top = y * EDGE.toDouble() / density
    val bounds = WorldBounds(
        left - BLEED / density, top - BLEED / density,
        left + (EDGE + BLEED) / density, top + (EDGE + BLEED) / density
    )
}

private class Tile(val key: TileKey, val strokes: List<Stroke>) {
    var bitmap: Bitmap? = null
    var image: ImageBitmap? = null
    var parent: Tile? = null
    val ready get() = image != null || strokes.isEmpty()
}

/**
 * Main owns the LRU, the frame plan and all Quadtree access. A single worker sees
 * only the immutable snapshot of one tile. Identity of that tile guards publication
 * even when a move, erase or undo arrives while the worker is drawing.
 */
internal class TileRasterCache(
    private val scope: CoroutineScope,
    private val pool: RasterBitmapPool,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val paths: StrokeGeometryCache = StrokeGeometryCache(4096)
) {
    private val cache = LinkedHashMap<TileKey, Tile>(64, 0.75f, true)
    private val visible = ArrayList<Tile>()
    private val tick = mutableIntStateOf(0)
    val version get() = tick.intValue
    private var running = false
    private var source: List<Stroke>? = null
    private var camera: ViewportState? = null
    private var width = 0
    private var height = 0
    private var firstX = 0L
    private var firstY = 0L
    private var endX = 0L
    private var endY = 0L
    private var hits = 0L
    private var misses = 0L
    val ready get() = visible.isNotEmpty() && visible.all { it.ready }
    // Clipping and replaying the same long stroke once per missing tile can
    // cost more than one vector pass for the entire viewport.
    val covered get() = visible.isNotEmpty() && visible.all { it.ready || it.parent != null }
    val count get() = cache.size

    fun stats() = "tiles=$count tileHits=$hits tileMisses=$misses"

    fun matches(strokes: List<Stroke>, viewport: ViewportState, w: Int, h: Int) =
        source === strokes && camera == viewport && width == w && height == h

    /**
     * Drop the frame plan but keep a small LRU of finished tiles. Reusing an
     * unchanged Bitmap preserves its generation ID and lets HWUI reuse its texture.
     * Remove unfinished entries so late worker results fail the identity check.
     */
    fun park(strokes: List<Stroke>) {
        if (source !== strokes) return clear()
        if (visible.isEmpty()) return
        visible.forEach { it.parent = null }
        visible.clear()
        camera = null
        val entries = cache.values.iterator()
        while (entries.hasNext()) {
            if (entries.next().image == null) entries.remove()
        }
        trimTo(IDLE_TILES)
        if (cache.isEmpty()) source = null
        tick.intValue++
    }

    private fun trimTo(capacity: Int) {
        while (cache.size > capacity) {
            val oldest = cache.entries.iterator()
            oldest.next().value.bitmap?.let(pool::retire)
            oldest.remove()
        }
    }

    fun clear() {
        if (source == null) return
        cache.values.forEach { it.bitmap?.let(pool::retire) }
        cache.clear()
        visible.clear()
        source = null
        tick.intValue++
    }

    private fun snapshot(tree: Quadtree, key: TileKey): List<Stroke> {
        val result = ArrayList<Stroke>()
        tree.query(key.bounds, result)
        result.sortBy { it.id }
        return result
    }

    // Find a small changed range without querying/sorting every cached tile on a pen lift.
    // For broad edits compare actual snapshots, preserving holes in a sparse selection.
    private fun invalidate(old: List<Stroke>, next: List<Stroke>, tree: Quadtree) {
        var first = 0
        var endOld = old.size
        var endNew = next.size
        while (first < minOf(endOld, endNew) && old[first] === next[first]) first++
        while (endOld > first && endNew > first && old[endOld - 1] === next[endNew - 1]) {
            endOld--
            endNew--
        }
        val iterator = cache.values.iterator()
        while (iterator.hasNext()) {
            val tile = iterator.next()
            val bounds = tile.key.bounds
            val dirty = if ((endOld - first) + (endNew - first) <= 32) {
                (first until endOld).any { old[it].bounds.intersects(bounds) } ||
                    (first until endNew).any { next[it].bounds.intersects(bounds) }
            } else {
                val now = snapshot(tree, tile.key)
                now.size != tile.strokes.size || now.indices.any { now[it] !== tile.strokes[it] }
            }
            if (dirty) {
                iterator.remove()
                tile.bitmap?.let(pool::retire)
            }
        }
    }

    fun request(strokes: List<Stroke>, tree: Quadtree, viewport: ViewportState, w: Int, h: Int, transforming: Boolean = false) {
        if (w <= 0 || h <= 0 || strokes.isEmpty()) return clear()
        val previous = source
        if (previous != null && previous !== strokes) invalidate(previous, strokes, tree)
        source = strokes
        camera = viewport
        width = w
        height = h
        val rect = viewport.worldBoundsOf(0f, 0f, w.toFloat(), h.toFloat())
        val zoom = log2(viewport.scale)
        // A small reversal near a power of two should not force another whole
        // level of bitmap uploads. Always refine to the nearest level at rest.
        val current = visible.firstOrNull()?.key
        var level = when {
            !transforming -> zoom.roundToInt()
            current != null && viewport.scale / current.density in 0.85..2.5 -> current.level
            else -> floor(zoom).toInt()
        }
        var step = EDGE / 2.0.pow(level)
        // Keep even very large screens bounded, without changing world coordinates.
        while ((ceil(rect.width / step) + 1) * (ceil(rect.height / step) + 1) > MAX_TILES) {
            level--
            step *= 2
        }
        val x0 = floor(rect.minX / step).toLong()
        val y0 = floor(rect.minY / step).toLong()
        val x1 = ceil(rect.maxX / step).toLong()
        val y1 = ceil(rect.maxY / step).toLong()
        if (previous === strokes && visible.firstOrNull()?.key?.level == level &&
            firstX == x0 && firstY == y0 && endX == x1 && endY == y1
        ) {
            // The camera changed but all tile snapshots and priorities remain usable.
            if (!running && !ready) generate()
            return
        }
        firstX = x0
        firstY = y0
        endX = x1
        endY = y1
        visible.forEach { it.parent = null }
        visible.clear()
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val key = TileKey(level, x, y)
                val tile = cache.getOrPut(key) { Tile(key, snapshot(tree, key)) }
                if (tile.ready) hits++ else misses++
                visible.add(tile)
            }
        }
        // Keep a small pan margin instead of filling the large-display budget on every device.
        trimTo((visible.size + 6).coerceIn(20, MAX_TILES))
        // Only reference parents still owned by the LRU. Never keep evicted images alive.
        for (tile in visible) {
            val k = tile.key
            tile.parent = if (tile.ready) null else cache[
                TileKey(level - 1, Math.floorDiv(k.x, 2L), Math.floorDiv(k.y, 2L))
            ]?.takeIf { it.image != null }
        }
        visible.sortBy { tile ->
            val dx = tile.key.left + step / 2 - (rect.minX + rect.maxX) / 2
            val dy = tile.key.top + step / 2 - (rect.minY + rect.maxY) / 2
            dx * dx + dy * dy
        }
        tick.intValue++
        if (!running && !ready) generate()
    }

    private fun generate() {
        running = true
        scope.launch {
            try {
                while (true) {
                    val tile = visible.firstOrNull { !it.ready } ?: break
                    val start = System.nanoTime()
                    val bitmap = try {
                        pool.whenAvailable { withContext(dispatcher) { render(tile) } }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: RuntimeException) {
                        android.util.Log.w(SCENE_PERF_TAG, "Tile render failed", error)
                        break
                    } catch (_: OutOfMemoryError) {
                        break
                    }
                    val valid = cache[tile.key] === tile
                    pool.record(start, valid)
                    if (valid) {
                        if (Trace.isEnabled()) Trace.setCounter("IC_tileReady", System.nanoTime())
                        bitmap.prepareToDraw()
                        tile.bitmap = bitmap
                        tile.image = bitmap.asImageBitmap()
                        tile.parent = null
                        tick.intValue++
                    } else {
                        pool.release(bitmap)
                    }
                }
            } finally {
                running = false
            }
        }
    }

    private fun render(tile: Tile): Bitmap {
        val bitmap = pool.acquire(SIDE, SIDE)
        try {
            bitmap.eraseColor(0)
            val key = tile.key
            val scale = key.density.toFloat()
            CanvasDrawScope().draw(
                Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()),
                Size(SIDE.toFloat(), SIDE.toFloat())
            ) {
                withTransform({
                    translate((-key.bounds.minX * scale).toFloat(), (-key.bounds.minY * scale).toFloat())
                    scale(scale, scale, Offset.Zero)
                }) { drawStrokeLayers(tile.strokes, paths, scale, 0f) }
            }
            return bitmap
        } catch (failure: Throwable) {
            pool.release(bitmap)
            throw failure
        }
    }

    fun draw(target: DrawScope, viewport: ViewportState, pathCache: StrokeGeometryCache) = with(target) {
        for (i in visible.indices) {
            val tile = visible[i]
            if (tile.strokes.isEmpty()) continue
            val key = tile.key
            val step = EDGE / key.density
            clipRect(
                viewport.worldToScreenX(key.left).roundToInt().toFloat(),
                viewport.worldToScreenY(key.top).roundToInt().toFloat(),
                viewport.worldToScreenX(key.left + step).roundToInt().toFloat(),
                viewport.worldToScreenY(key.top + step).roundToInt().toFloat()
            ) {
                val raster = tile.parent ?: tile
                val image = raster.image
                if (image != null) {
                    val ratio = (viewport.scale / raster.key.density).toFloat()
                    withTransform({
                        translate(
                            viewport.worldToScreenX(raster.key.bounds.minX),
                            viewport.worldToScreenY(raster.key.bounds.minY)
                        )
                        scale(ratio, ratio, Offset.Zero)
                    }) { drawImage(image) }
                } else {
                    val zoom = viewport.scale.toFloat()
                    withTransform({
                        translate(viewport.offsetX.toFloat(), viewport.offsetY.toFloat())
                        scale(zoom, zoom, Offset.Zero)
                    }) { drawStrokeLayers(tile.strokes, pathCache, zoom, 0f) }
                }
            }
        }
    }
}
