package com.infinitecanvas.board.presentation.screen.home

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.BoardTransferError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun interface BoardExportFolder {
    suspend fun write(transfer: BoardTransfer, id: Long, name: String): BoardExportResult
}

internal fun exportFolder(resolver: ContentResolver, tree: Uri) = BoardExportFolder { transfer, id, name ->
    withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val document = DocumentsContract.createDocument(resolver, parent, INF_CANVAS_MIME, name)
            ?: return@withContext BoardExportResult.Failed(BoardTransferError.IO_ERROR)
        var complete = false
        try {
            val result = transfer.exportBoard(id, document)
            complete = result is BoardExportResult.Success
            result
        } finally {
            // Удаляем только созданный нами неполный файл, если провайдер это разрешает.
            if (!complete) runCatching { DocumentsContract.deleteDocument(resolver, document) }
        }
    }
}
