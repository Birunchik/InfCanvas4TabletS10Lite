package com.infinitecanvas.board.domain.repository

import com.infinitecanvas.board.domain.model.BoardDocument
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import kotlinx.coroutines.flow.Flow

// Контракт не знает про Room и файлы: порядок записи «сначала файл, потом БД» —
// обязанность реализации, интерфейс её не фиксирует.
interface BoardRepository {
    fun observeFolders(): Flow<List<Folder>>
    fun observeAllBoards(): Flow<List<BoardSummary>>
    // «Без папки» — отдельный метод: сравнение `folder_id = :folderId` не
    // возвращает строки с NULL, поэтому нужен явный IS NULL.
    fun observeBoardsByFolder(folderId: Long): Flow<List<BoardSummary>>
    fun observeUnassignedBoards(): Flow<List<BoardSummary>>

    suspend fun createFolder(name: String, colorArgb: Int? = null): Long
    suspend fun renameFolder(folderId: Long, newName: String)
    // Доски папки не удаляются: FK onDelete=SET_NULL переводит их в «без папки».
    suspend fun deleteFolder(folderId: Long)

    suspend fun deleteFolders(folderIds: Set<Long>) {
        folderIds.forEach { deleteFolder(it) }
    }

    suspend fun createBoard(title: String, folderId: Long? = null): Long
    suspend fun loadBoard(boardId: Long): BoardDocument?

    suspend fun setBoardPinned(boardId: Long, isPinned: Boolean)
    suspend fun setBoardsPinned(boardIds: Set<Long>, isPinned: Boolean) {
        boardIds.forEach { setBoardPinned(it, isPinned) }
    }

    // thumbnailPath=null — «не трогать превью», а не «удалить»: реализация
    // прокидывает null в COALESCE(:thumbnailPath, thumbnail_path).
    suspend fun saveBoardContent(
        boardId: Long,
        strokes: List<Stroke>,
        images: List<BoardImage>,
        viewport: ViewportState,
        thumbnailPath: String? = null,
        settings: BoardSettings = BoardSettings()
    )
    suspend fun renameBoard(boardId: Long, newTitle: String)
    suspend fun moveBoardToFolder(boardId: Long, targetFolderId: Long?)

    suspend fun moveBoardsToFolder(boardIds: Set<Long>, targetFolderId: Long?) {
        boardIds.forEach { moveBoardToFolder(it, targetFolderId) }
    }
    suspend fun deleteBoard(boardId: Long)

    suspend fun deleteBoards(boardIds: Set<Long>) {
        boardIds.forEach { deleteBoard(it) }
    }

    suspend fun getSuggestedBoardTitle(prefix: String): String
}
