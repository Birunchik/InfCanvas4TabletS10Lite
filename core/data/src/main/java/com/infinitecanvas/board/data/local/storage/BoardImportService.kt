package com.infinitecanvas.board.data.local.storage

import com.infinitecanvas.board.data.local.db.BoardDao
import com.infinitecanvas.board.data.local.db.BoardEntity
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.port.ImageStore
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.FileOutputStream
import java.io.InputStream

internal class BoardImportService(
    private val dao: BoardDao,
    private val fileStorage: BoardFileStorage,
    private val imageStore: ImageStore,
    private val thumbnailGenerator: BoardThumbnailer
) {
    /**
     * Импортирует доску из [source] как **новую** доску (владеет и закрывает поток).
     * Возвращает id новой доски.
     */
    internal suspend fun importBoardFrom(source: InputStream, folderId: Long?): BoardImportResult {
        // ── Фаза чтения: любые ошибки = повреждённый файл ──
        val container = try {
            BoardArchiveReader.readContainer(source)
        } catch (e: Exception) {
            return BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE)
        }

        val containerVersion = container.manifest.optInt("containerVersion", -1)
        if (containerVersion != CONTAINER_VERSION) {
            return BoardImportResult.Failed(BoardTransferError.UNSUPPORTED_VERSION)
        }

        val rawTitle = container.manifest.optString("title", "").trim()
        if (rawTitle.isEmpty()) {
            return BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE)
        }

        val payload = try {
            DataInputStream(ByteArrayInputStream(container.boardBytes)).use {
                fileStorage.readPayloadStrict(it)
            }
        } catch (e: BoardFormatException) {
            return BoardImportResult.Failed(
                if (e.unsupportedVersion) BoardTransferError.UNSUPPORTED_VERSION
                else BoardTransferError.CORRUPTED_FILE
            )
        } catch (e: Exception) {
            return BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE)
        }

        // Имена файлов и их наличие в архиве проверяем до создания строки в БД,
        // чтобы неудачный импорт не оставлял мусора.
        for (img in payload.images) {
            if (!isSafeFileName(img.fileName)) {
                return BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE)
            }
            if (!container.imageBytes.containsKey(img.fileName)) {
                return BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE)
            }
        }

        // ── Фаза записи: при сбое откатываем частично созданную доску ──
        val title = dedupeTitle(rawTitle)
        val now = System.currentTimeMillis()
        val newId = dao.insertBoard(
            BoardEntity(
                folderId = folderId,
                title = title,
                updatedAt = now,
                strokesCount = payload.strokes.size,
                thumbnailPath = null
            )
        )

        try {
            for (img in payload.images) {
                writeImageFile(newId, img.fileName, container.imageBytes.getValue(img.fileName))
            }
            fileStorage.writeBoardPayload(
                boardId = newId,
                strokes = payload.strokes,
                images = payload.images,
                viewport = payload.viewport,
                settings = payload.settings
            )
            val thumbPath = thumbnailGenerator.generateAndSave(
                boardId = newId,
                strokes = payload.strokes,
                images = payload.images
            )
            dao.updateBoardStats(
                boardId = newId,
                updatedAt = now,
                strokesCount = payload.strokes.size,
                thumbnailPath = thumbPath
            )
        } catch (e: Exception) {
            dao.deleteBoard(newId)
            fileStorage.deleteBoardFiles(newId)
            imageStore.deleteAll(newId)
            return BoardImportResult.Failed(BoardTransferError.IO_ERROR)
        }

        return BoardImportResult.Success(newId)
    }

    private fun writeImageFile(boardId: Long, fileName: String, bytes: ByteArray) {
        val target = imageStore.fileFor(boardId, fileName)
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { it.write(bytes) }
    }
    private suspend fun dedupeTitle(desired: String): String {
        val titles = dao.getAllBoardTitles().toSet()
        if (desired !in titles) return desired
        var i = 2
        while ("$desired ($i)" in titles) i++
        return "$desired ($i)"
    }
}
