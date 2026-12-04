package com.infinitecanvas.board.domain.port

import android.net.Uri
import java.io.File

/**
 * Причина, по которой импорт/экспорт доски не удался. Отдельные причины нужны,
 * чтобы UI показал точное сообщение, а не один общий «что-то пошло не так».
 */
enum class BoardTransferError {
    /** Доска с таким id не найдена в базе. */
    BOARD_NOT_FOUND,

    /** Файл/контейнер из более новой (или неизвестной) версии. */
    UNSUPPORTED_VERSION,

    /** Файл повреждён: битый архив, неверный manifest, мусор в payload. */
    CORRUPTED_FILE,

    /** Не удалось прочитать/записать файл (диск, SAF, права). */
    IO_ERROR,
}

/** Результат импорта доски из внешнего файла. */
sealed interface BoardImportResult {
    data class Success(val boardId: Long) : BoardImportResult
    data class Failed(val error: BoardTransferError) : BoardImportResult
}

/** Результат экспорта доски во внешний файл. */
sealed interface BoardExportResult {
    data object Success : BoardExportResult
    data class Failed(val error: BoardTransferError) : BoardExportResult
}

/**
 * Перенос доски между приложением и внешним файлом.
 *
 * Экспорт упаковывает доску (штрихи, фото, viewport, настройки доски) в
 * самодостаточный файл; импорт восстанавливает её как **новую** доску, которую
 * можно редактировать дальше.
 *
 * Реализация — `:core:data` (ZIP-контейнер), связывание — `AppContainer`.
 * `Uri` — единственная Android-зависимость порта (как в [ImageStore]).
 */
interface BoardTransfer {
    /** Экспортирует доску в URI, выбранный системным пикером (SAF). */
    suspend fun exportBoard(boardId: Long, destinationUri: Uri): BoardExportResult

    /**
     * Экспортирует доску в локальный файл. Нужен для «Поделиться» и резервных копий:
     * файл пишется напрямую, без ContentResolver, а отдаётся наружу через FileProvider.
     */
    suspend fun exportBoard(boardId: Long, destination: File): BoardExportResult

    suspend fun importBoard(sourceUri: Uri, folderId: Long?): BoardImportResult
}
