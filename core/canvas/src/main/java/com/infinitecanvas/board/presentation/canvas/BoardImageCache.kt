package com.infinitecanvas.board.presentation.canvas

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.infinitecanvas.board.domain.port.ImageStore
import java.util.Collections
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 
 * Интерфейс декодера изображений.
 * 
 * Служит швом (seam) для тестируемости: позволяет подменять реальный [BitmapFactory.decodeFile]
 * в юнит-тестах без использования тяжеловесных теней Robolectric (Robolectric Shadows).
 */
fun interface ImageDecoder {
    fun decode(file: File): ImageBitmap?
}

/**
 * LRU-кэш битмапов изображений на холсте с фоновой асинхронной подгрузкой.
 *
 * @param imageStore Порт доступа к файловому хранилищу изображений доски.
 * @param scope Корутин-скоп для выполнения фоновой загрузки файлов.
 * @param onImageLoaded Колбэк, вызываемый после успешной подгрузки битмапа в кэш (триггерит перерисовку Canvas).
 * @param decoder Декодер файлов в [ImageBitmap].
 * @param ioDispatcher Диспетчер для выполнения операций ввода-вывода (по умолчанию [Dispatchers.IO]).
 * @param maxCacheKb Максимальный объем памяти кэша в килобайтах (по умолчанию 64 МБ).
 */
class BoardImageCache(
    private val imageStore: ImageStore,
    private val scope: CoroutineScope,
    private val onImageLoaded: () -> Unit,
    private val decoder: ImageDecoder = ImageDecoder { file ->
        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    maxCacheKb: Int = 64 * 1024
) {
    private val cache = object : LruCache<String, ImageBitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L)
                .toInt()
                .coerceAtLeast(1)
        }
    }
    private val inFlightKeys = Collections.synchronizedSet(HashSet<String>())
    fun getOrLoad(boardId: Long, fileName: String): ImageBitmap? {
        val key = "$boardId/$fileName"
        cache.get(key)?.let { return it }

        if (inFlightKeys.add(key)) {
            scope.launch {
                try {
                    val loaded = withContext(ioDispatcher) {
                        val file = imageStore.fileFor(boardId, fileName)
                        if (!file.exists()) return@withContext null
                        decoder.decode(file)
                    }
                    if (loaded != null) {
                        cache.put(key, loaded)
                        onImageLoaded()
                    }
                } finally {
                    inFlightKeys.remove(key)
                }
            }
        }
        return null
    }
    @VisibleForTesting
    internal fun cachedEntryCount(): Int = cache.size()
}