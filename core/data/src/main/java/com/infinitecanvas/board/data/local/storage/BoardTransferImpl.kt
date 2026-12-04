package com.infinitecanvas.board.data.local.storage

import android.content.Context
import android.net.Uri
import com.infinitecanvas.board.data.local.db.AppDatabase
import com.infinitecanvas.board.data.local.db.BoardDao
import com.infinitecanvas.board.data.local.db.BoardEntity
import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.port.ImageStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Перенос доски в самодостаточный ZIP-файл и обратно.
 *
 * Контейнер (`.infcanvas`) — это ZIP со строго фиксированными именами записей:
 * ```
 * manifest.json    — версия контейнера, название доски, время экспорта
 * board.bin        — payload доски (тот же бинарный кодек, что и board_<id>.bin)
 * images/<name>    — файлы фотографий, имена совпадают с BoardImage.fileName
 * ```
 *
 * Формат контейнера версионируется отдельно ([CONTAINER_VERSION]) от формата доски
 * (`BoardFileStorage.FORMAT_VERSION`): импорт проверяет оба. Чужая версия любого из
 * них — явная ошибка, а не молчаливая пустая доска.
 *
 * internal: наружу отдаётся только доменный [BoardTransfer] через [createBoardTransfer].
 */
internal class BoardTransferImpl(
    private val context: Context,
    private val dao: BoardDao,
    private val fileStorage: BoardFileStorage,
    private val imageStore: ImageStore,
    private val thumbnailGenerator: BoardThumbnailer
) : BoardTransfer {

    override suspend fun exportBoard(boardId: Long, destinationUri: Uri): BoardExportResult =
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(destinationUri)
                ?: return@withContext BoardExportResult.Failed(BoardTransferError.IO_ERROR)
            exportBoardTo(out, boardId)
        }

    override suspend fun exportBoard(boardId: Long, destination: File): BoardExportResult =
        withContext(Dispatchers.IO) {
            destination.parentFile?.mkdirs()
            FileOutputStream(destination).use { out ->
                exportBoardTo(out, boardId)
            }
        }

    override suspend fun importBoard(sourceUri: Uri, folderId: Long?): BoardImportResult =
        withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext BoardImportResult.Failed(BoardTransferError.IO_ERROR)
            importBoardFrom(input, folderId)
        }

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

    /**
     * Импортирует доску из [source] как **новую** доску (владеет и закрывает поток).
     * Возвращает id новой доски.
     */
    internal suspend fun importBoardFrom(source: InputStream, folderId: Long?): BoardImportResult {
        // ── Фаза чтения: любые ошибки = повреждённый файл ──
        val container = try {
            readContainer(source)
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

    // ── Внутренние помощники ──

    private data class Container(
        val manifest: JSONObject,
        val boardBytes: ByteArray,
        val imageBytes: Map<String, ByteArray>
    )

    // Имя файла обязано быть простым именем без разделителей пути и без "..":
    // иначе импорт смог бы выйти за пределы каталога доски (zip-slip).
    private fun isSafeFileName(name: String): Boolean {
        if (name.isEmpty() || name == "." || name == "..") return false
        if (name.contains('/') || name.contains('\\')) return false
        if (name.contains("..")) return false
        return true
    }

    private fun readContainer(source: InputStream): Container {
        var manifest: JSONObject? = null
        var boardBytes: ByteArray? = null
        val imageBytes = HashMap<String, ByteArray>()

        ZipInputStream(BufferedInputStream(source)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == MANIFEST_ENTRY ->
                        manifest = JSONObject(String(readEntryBytes(zip, MAX_MANIFEST_BYTES), Charsets.UTF_8))
                    name == BOARD_ENTRY ->
                        boardBytes = readEntryBytes(zip, MAX_PAYLOAD_BYTES)
                    name.startsWith(IMAGES_DIR) -> {
                        val fileName = name.removePrefix(IMAGES_DIR)
                        if (isSafeFileName(fileName)) {
                            imageBytes[fileName] = readEntryBytes(zip, MAX_IMAGE_BYTES)
                        }
                        // Записи с небезопасным именем игнорируем: они не попадут в ссылки payload.
                    }
                    else -> Unit // неизвестные записи игнорируем (расширяемость вперёд)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        return Container(
            manifest = manifest ?: throw IllegalArgumentException("missing manifest"),
            boardBytes = boardBytes ?: throw IllegalArgumentException("missing board.bin"),
            imageBytes = imageBytes
        )
    }

    private fun readEntryBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IllegalArgumentException("entry exceeds $maxBytes bytes")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun writeImageFile(boardId: Long, fileName: String, bytes: ByteArray) {
        val target = imageStore.fileFor(boardId, fileName)
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { it.write(bytes) }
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

    private suspend fun dedupeTitle(desired: String): String {
        val titles = dao.getAllBoardTitles().toSet()
        if (desired !in titles) return desired
        var i = 2
        while ("$desired ($i)" in titles) i++
        return "$desired ($i)"
    }

    private companion object {
        /** Версия ZIP-контейнера. Растёт только при изменении раскладки контейнера. */
        const val CONTAINER_VERSION = 1

        const val MANIFEST_ENTRY = "manifest.json"
        const val BOARD_ENTRY = "board.bin"
        const val IMAGES_DIR = "images/"

        // Верхние границы на записи архива: мусор/злонамеренный файл не должен
        // раздуть память при распаковке.
        const val MAX_MANIFEST_BYTES = 64 * 1024
        const val MAX_PAYLOAD_BYTES = 64 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
    }
}

/**
 * Фабрика для composition root (`:app`): скрывает Room/DAO и файловые реализации.
 * `BoardTransferImpl` остаётся `internal`, наружу — только доменный [BoardTransfer].
 */
fun createBoardTransfer(
    context: Context,
    fileStorage: BoardFileStorage,
    imageStore: ImageStore,
    thumbnailGenerator: BoardThumbnailer
): BoardTransfer {
    val dao = AppDatabase.getInstance(context.applicationContext).boardDao()
    return BoardTransferImpl(
        context = context.applicationContext,
        dao = dao,
        fileStorage = fileStorage,
        imageStore = imageStore,
        thumbnailGenerator = thumbnailGenerator
    )
}
