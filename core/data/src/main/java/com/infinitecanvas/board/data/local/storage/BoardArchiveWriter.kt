package com.infinitecanvas.board.data.local.storage

import android.net.Uri
import com.infinitecanvas.board.data.local.db.BoardDao
import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.port.ImageStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

internal class BoardArchiveWriter(
    private val dao: BoardDao,
    private val fileStorage: BoardFileStorage,
    private val imageStore: ImageStore,
) {
    /**
     * Экспортирует доску в [destination] (владеет и закрывает поток).
     * Выделено от Uri-обёртки, чтобы тесты гоняли кодек без ContentResolver.
     */
    internal suspend fun exportBoardTo(destination: OutputStream, boardId: Long): BoardExportResult {
        try {
            val entity = dao.getBoardById(boardId)
                ?: return BoardExportResult.Failed(BoardTransferError.BOARD_NOT_FOUND)

            val payload = readBoardPayloadStrict(boardId)

            // Проверяем файлы картинок ДО записи архива: экспорт обязан быть целостным.
            val imageFiles = payload.images.map { img ->
                if (!isSafeFileName(img.fileName)) {
                    return BoardExportResult.Failed(BoardTransferError.CORRUPTED_FILE)
                }
                val file = imageStore.fileFor(boardId, img.fileName)
                if (!file.exists()) {
                    return BoardExportResult.Failed(BoardTransferError.CORRUPTED_FILE)
                }
                img.fileName to file
            }

            val manifest = JSONObject().apply {
                put("containerVersion", CONTAINER_VERSION)
                put("title", entity.title)
                put("exportedAt", System.currentTimeMillis())
            }.toString()

            ZipOutputStream(BufferedOutputStream(destination)).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(manifest.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry(BOARD_ENTRY))
                zip.write(encodePayload(payload))
                zip.closeEntry()

                for ((fileName, file) in imageFiles) {
                    zip.putNextEntry(ZipEntry(IMAGES_DIR + fileName))
                    FileInputStream(file).use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }

            return BoardExportResult.Success
        } catch (e: BoardFormatException) {
            return BoardExportResult.Failed(
                if (e.unsupportedVersion) BoardTransferError.UNSUPPORTED_VERSION
                else BoardTransferError.CORRUPTED_FILE
            )
        } catch (e: Exception) {
            return BoardExportResult.Failed(BoardTransferError.IO_ERROR)
        }
    }
    private fun readBoardPayloadStrict(boardId: Long): BoardFileStorage.StoredCanvasPayload {
        val file = fileStorage.getBoardFile(boardId)
        if (!file.exists() || file.length() == 0L) {
            return BoardFileStorage.StoredCanvasPayload(emptyList(), emptyList(), ViewportState(), BoardSettings())
        }
        return DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use {
            fileStorage.readPayloadStrict(it)
        }
    }

    private fun encodePayload(payload: BoardFileStorage.StoredCanvasPayload): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            fileStorage.writePayload(it, payload.strokes, payload.images, payload.viewport, payload.settings)
        }
        return out.toByteArray()
    }
}
