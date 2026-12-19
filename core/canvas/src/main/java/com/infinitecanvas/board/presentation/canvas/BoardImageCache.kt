package com.infinitecanvas.board.presentation.canvas

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.presentation.canvas.raster.worldBoundsOf
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

fun interface ImageDecoder {
    fun decode(file: File): ImageBitmap?
}

private data class Target(val width: Int, val height: Int, val budgetKb: Int) {
    fun sample(w: Int, h: Int): Int {
        var step = 1
        while (w / step / 2 >= width && h / step / 2 >= height) step *= 2
        // One oversized photo must not continually evict the other visible photos.
        while (ceil(w.toDouble() / step) * ceil(h.toDouble() / step) > budgetKb * 256.0) {
            step *= 2
        }
        return step
    }
}

private data class Photo(
    val bitmap: ImageBitmap, val kb: Int, val originalWidth: Int,
    val originalHeight: Int, val sample: Int
)

/**
 * The UI thread owns the visible set, requests and LRU. Decode at most two
 * files at a time. An optional custom decoder supplies a fixed resolution.
 */
class BoardImageCache(
    private val imageStore: ImageStore,
    private val scope: CoroutineScope,
    private val onImageLoaded: () -> Unit,
    private val decoder: ImageDecoder? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxCacheKb: Int = 32 * 1024
) {
    private var allPhotosReady = false
    private val cache = object : LruCache<String, Photo>(maxCacheKb) {
        override fun sizeOf(key: String, value: Photo) = value.kb

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Photo, newValue: Photo?) {
            allPhotosReady = false
        }
    }
    private val permits = Semaphore(2)
    private val inFlight = HashSet<String>()
    private val targets = HashMap<String, Target>()
    private var source: List<BoardImage>? = null
    private val keys = HashMap<String, String>()
    private val visible = HashMap<String, String>()
    private var currentBoard: Long? = null
    private var moving = false

    /** For standalone callers without a viewport. */
    fun getOrLoad(boardId: Long, fileName: String): ImageBitmap? {
        val key = "$boardId/$fileName"
        cache.get(key)?.let { return it.bitmap }
        targets[key] = Target(Int.MAX_VALUE, Int.MAX_VALUE, maxCacheKb)
        enqueue(boardId, fileName, key)
        return null
    }

    /** Called from the viewport effect. No file access or loading in draw. */
    internal fun prepare(
        boardId: Long, images: List<BoardImage>, camera: ViewportState,
        width: Int, height: Int, transforming: Boolean
    ) {
        if (currentBoard != boardId) {
            cache.evictAll()
            currentBoard = boardId
            source = null
        }
        if (source !== images) {
            allPhotosReady = false
            source = images
            if (keys.isNotEmpty()) {
                val removed = keys.keys.toMutableSet()
                for (image in images) removed.remove(image.fileName)
                for (file in removed) cache.remove(keys.getValue(file))
            }
            keys.clear()
            for (image in images) keys[image.fileName] = "$boardId/${image.fileName}"
        }
        moving = transforming
        // No camera position can reveal an uncached file. Always recompute
        // resolution and per-file budgets when the gesture ends.
        // A new pinch must first cancel upgrades queued by the previous settle.
        if (moving && allPhotosReady && targets.isEmpty()) return
        targets.clear()
        visible.clear()
        if (images.isEmpty()) {
            if (cache.size() > 0) cache.evictAll()
            return
        }
        if (width <= 0 || height <= 0) return
        val world = camera.worldBoundsOf(0f, 0f, width.toFloat(), height.toFloat())
        for (image in images) {
            val b = image.bounds
            if (image.isPinned) {
                if (!b.intersects(0.0, 0.0, width.toDouble(), height.toDouble())) continue
            } else if (!b.intersects(world)) continue
            val key = keys.getValue(image.fileName)
            visible[image.fileName] = key
            // Pinch frames reuse the current bitmap, with no new decode target.
            if (moving && cache.get(key) != null) continue
            val scale = if (image.isPinned) 1.0 else camera.scale
            val crop = image.cropRect
            val previous = targets[key]
            targets[key] = Target(
                maxOf(1, previous?.width ?: 0, ceil(b.width * scale / crop.width).toInt()),
                maxOf(1, previous?.height ?: 0, ceil(b.height * scale / crop.height).toInt()),
                maxCacheKb
            )
        }
        if (moving && targets.isEmpty()) {
            allPhotosReady = visible.size == keys.size
            return
        }
        val share = (maxCacheKb / visible.size.coerceAtLeast(1)).coerceAtLeast(1)
        for ((file, key) in visible) {
            val requested = targets[key] ?: continue
            val target = requested.copy(budgetKb = share)
            targets[key] = target
            val entry = cache.get(key)
            val oversized = entry != null && entry.kb > share && decoder == null
            if (oversized) cache.remove(key)
            if (entry == null || oversized || needsResize(entry, target)) enqueue(boardId, file, key)
        }
    }

    internal fun cached(boardId: Long, fileName: String): ImageBitmap? {
        if (currentBoard != boardId) return null
        return cache.get(keys[fileName] ?: return null)?.bitmap
    }

    private fun needsResize(entry: Photo, target: Target) = !moving && decoder == null &&
        target.sample(entry.originalWidth, entry.originalHeight) != entry.sample

    private fun enqueue(boardId: Long, fileName: String, key: String) {
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                permits.withPermit {
                    while (true) {
                        val target = targets[key] ?: break
                        val photo = withContext(ioDispatcher) {
                            val file = imageStore.fileFor(boardId, fileName)
                            if (!file.exists()) null else decode(file, target)
                        } ?: break
                        val latest = targets[key] ?: break
                        if (photo.kb > maxCacheKb) break
                        if (decoder == null && photo.kb > latest.budgetKb && latest != target) continue
                        // A pinch may have ended while the preview was decoding.
                        if (latest != target && needsResize(photo, latest)) continue
                        if (decoder == null) photo.bitmap.prepareToDraw()
                        cache.put(key, photo)
                        onImageLoaded()
                        break
                    }
                }
            } finally {
                inFlight.remove(key)
                if (currentBoard == null) targets.remove(key)
            }
        }
    }

    // Экспорт работает в фоне, не меняет экранный LRU и его целевое разрешение.
    internal fun decodeForExport(boardId: Long, image: BoardImage, scale: Double): ImageBitmap? {
        val target = Target(
            ceil(image.bounds.width * scale / image.cropRect.width).toInt().coerceAtLeast(1),
            ceil(image.bounds.height * scale / image.cropRect.height).toInt().coerceAtLeast(1),
            minOf(maxCacheKb, 16 * 1024)
        )
        return decode(imageStore.fileFor(boardId, image.fileName), target)?.bitmap
    }

    private fun decode(file: File, target: Target): Photo? {
        if (decoder != null) {
            val image = decoder.decode(file) ?: return null
            return Photo(image, ((image.width.toLong() * image.height + 255) / 256).toInt(),
                image.width, image.height, 1)
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val w = options.outWidth
        val h = options.outHeight
        if (w <= 0 || h <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = target.sample(w, h)
        val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
        return Photo(bitmap.asImageBitmap(), (bitmap.allocationByteCount + 1023) / 1024,
            w, h, options.inSampleSize)
    }

    @VisibleForTesting
    internal fun cachedEntryCount() = cache.snapshot().size

    @VisibleForTesting
    internal fun sizeKb() = cache.size()
}
