package com.infinitecanvas.board.data.local.storage

import android.graphics.Bitmap
import android.graphics.Path
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.ImageStore
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Рендер — CPU-работа (Path/Bitmap), поэтому Dispatchers.Default, а запись файла
// уходит в IO. Параллельные вызовы для одной доски делят один .tmp — не запускать.
class ThumbnailGenerator(
    private val fileStorage: BoardFileStorage,
    imageStore: ImageStore
) : BoardThumbnailer {
    private val renderer = ThumbnailRenderer(imageStore)

    // null = видимого контента нет (пустая доска), и файл превью при этом удаляется.
    // Вызывающий не должен сохранять null как путь: в БД останется ссылка на удалённый файл.
    override suspend fun generateAndSave(
        boardId: Long,
        strokes: List<Stroke>,
        images: List<BoardImage>
    ): String? = withContext(Dispatchers.Default) {
        val outFile = fileStorage.getThumbnailFile(boardId)
        // Закреплённые изображения живут в экранных координатах и не часть мира —
        // в кадр превью они не входят.
        val worldImages = images.filterNot { it.isPinned }

        if (strokes.isEmpty() && worldImages.isEmpty()) {
            if (outFile.exists()) outFile.delete()
            return@withContext null
        }

        val bitmap = renderer.render(boardId, strokes, worldImages) ?: return@withContext null
        try {
            // Запись — в IO; temp+rename не даёт читателю увидеть недописанный webp.
            // fsync нет, поэтому при сбое питания файл превью можно потерять.
            withContext(Dispatchers.IO) {
                val tempFile = File(outFile.parentFile, "${outFile.name}.tmp")
                FileOutputStream(tempFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, fos)
                    fos.flush()
                }
                if (outFile.exists()) outFile.delete()
                tempFile.renameTo(outFile)
            }

            outFile.absolutePath
        } finally {
            bitmap.recycle()
        }
    }
}
