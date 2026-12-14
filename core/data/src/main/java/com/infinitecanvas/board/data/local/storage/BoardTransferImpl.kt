package com.infinitecanvas.board.data.local.storage

import android.content.Context
import android.net.Uri
import com.infinitecanvas.board.data.local.db.AppDatabase
import com.infinitecanvas.board.data.local.db.BoardDao
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.port.ImageStore
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    dao: BoardDao,
    fileStorage: BoardFileStorage,
    imageStore: ImageStore,
    thumbnailGenerator: BoardThumbnailer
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

    private val writer = BoardArchiveWriter(dao, fileStorage, imageStore)
    private val importer = BoardImportService(dao, fileStorage, imageStore, thumbnailGenerator)

    internal suspend fun exportBoardTo(destination: OutputStream, boardId: Long) =
        writer.exportBoardTo(destination, boardId)

    internal suspend fun importBoardFrom(source: InputStream, folderId: Long?) =
        importer.importBoardFrom(source, folderId)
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
