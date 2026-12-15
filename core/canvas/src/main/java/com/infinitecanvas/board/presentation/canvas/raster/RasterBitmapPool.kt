package com.infinitecanvas.board.presentation.canvas.raster

import android.graphics.Bitmap
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One budget for world, tile and drag bitmaps, including work in progress.
 * Published images can still be referenced by a recorded graphicsLayer. Never
 * recycle them, and only return them to the free list after two frame boundaries.
 */
internal class RasterBitmapPool(
    private val frames: CoroutineScope? = null,
    private val limit: Long = 128L * 1024 * 1024
) {
    internal class BudgetBusy : IllegalStateException("Raster budget exhausted")

    // A previous layer can be awaiting retirement at the exact moment modes switch.
    suspend fun <T> whenAvailable(render: suspend () -> T): T {
        if (frames != null) {
            repeat(3) {
                try {
                    return render()
                } catch (_: BudgetBusy) {
                    withFrameNanos { }
                }
            }
        }
        return render()
    }

    private val free = ArrayDeque<Bitmap>()
    private var bytes = 0L
    private var hits = 0L
    private var misses = 0L
    private var renders = 0L
    private var discarded = 0L
    private var nanos = 0L

    fun acquire(width: Int, height: Int): Bitmap {
        val needed = width.toLong() * height * 4
        synchronized(this) {
            val index = free.indexOfFirst { it.width == width && it.height == height }
            if (index >= 0) {
                hits++
                return free.removeAt(index)
            }
            while (bytes + needed > limit && free.isNotEmpty()) {
                bytes -= free.removeFirst().allocationByteCount
            }
            if (bytes + needed > limit) throw BudgetBusy()
            misses++
            bytes += needed
        }
        // Reserve before allocating. A large native allocation must not block Main on the lock.
        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (failure: Throwable) {
            synchronized(this) { bytes -= needed }
            throw failure
        }
        synchronized(this) {
            bytes += bitmap.allocationByteCount - needed
            if (bytes > limit) {
                bytes -= bitmap.allocationByteCount
                throw BudgetBusy()
            }
        }
        return bitmap
    }

    @Synchronized
    fun release(bitmap: Bitmap) {
        free.addLast(bitmap)
        // Keep enough 516px tiles for the next pinch under the same byte ceiling.
        while (free.size > 12 || free.sumOf { it.allocationByteCount.toLong() } > minOf(limit / 2, 16L * 1024 * 1024)) {
            bytes -= free.removeFirst().allocationByteCount
        }
    }

    fun retire(bitmap: Bitmap) {
        if (frames == null) return release(bitmap)
        frames.launch {
            repeat(2) { withFrameNanos { } }
            release(bitmap)
        }
    }

    @Synchronized
    fun record(start: Long, accepted: Boolean) {
        renders++
        nanos += System.nanoTime() - start
        if (!accepted) discarded++
    }

    @Synchronized
    fun stats() = "rasterBytes=$bytes poolHits=$hits allocations=$misses generated=$renders " +
        "discarded=$discarded meanUs=${nanos / renders.coerceAtLeast(1) / 1000}"
}
