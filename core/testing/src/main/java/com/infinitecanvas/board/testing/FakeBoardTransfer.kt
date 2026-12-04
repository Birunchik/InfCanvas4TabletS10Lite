package com.infinitecanvas.board.testing

import android.net.Uri
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardTransfer
import java.io.File

/**
 * Фейк порта переноса досок: фиксирует вызовы и позволяет управлять ответом.
 * Дефолт — успех (импорт возвращает доску с id = 1), чтобы HomeViewModelTest
 * не ломался при добавлении BoardTransfer в конструктор.
 */
class FakeBoardTransfer : BoardTransfer {

    val exportCalls = mutableListOf<Pair<Long, Uri>>()
    val exportFileCalls = mutableListOf<Pair<Long, File>>()
    val importCalls = mutableListOf<Pair<Uri, Long?>>()

    var exportResult: BoardExportResult = BoardExportResult.Success
    var importResult: BoardImportResult = BoardImportResult.Success(boardId = 1L)

    override suspend fun exportBoard(boardId: Long, destinationUri: Uri): BoardExportResult {
        exportCalls += boardId to destinationUri
        return exportResult
    }

    override suspend fun exportBoard(boardId: Long, destination: File): BoardExportResult {
        exportFileCalls += boardId to destination
        return exportResult
    }

    override suspend fun importBoard(sourceUri: Uri, folderId: Long?): BoardImportResult {
        importCalls += sourceUri to folderId
        return importResult
    }
}
