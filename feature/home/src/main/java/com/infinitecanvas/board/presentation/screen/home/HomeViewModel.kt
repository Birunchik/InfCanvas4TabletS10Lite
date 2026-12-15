package com.infinitecanvas.board.presentation.screen.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.sortedForDisplay
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.repository.BoardRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private fun <T> Set<T>.toggle(value: T): Set<T> =
    if (value in this) this - value else this + value

internal data class OpenBoardEvent(val id: Long, val createdTitle: String? = null)

/**
 * Состояние экрана собирается одним combine: порядок эмита предсказуем,
 * а фильтр и поиск переживают пересоздание Activity.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class HomeViewModel(
    private val repository: BoardRepository,
    private val settingsStore: AppSettingsStore,
    private val boardTransfer: BoardTransfer
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow<FolderFilter>(FolderFilter.All)
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: String get() = _searchQuery.value
    private val _sortOrder = MutableStateFlow(BoardSortOrder.UPDATED_AT_DESC)
    private val selection = MutableStateFlow<HomeSelection>(HomeSelection.None)

    // Одноразовое событие: SharedFlow, а не StateFlow, иначе повторная навигация при рекомпозиции
    private val _openBoardEvents = MutableSharedFlow<OpenBoardEvent>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val openBoardEvents = _openBoardEvents.asSharedFlow()

    private val _errorEvents = MutableSharedFlow<HomeError>(extraBufferCapacity = 1)
    val errorEvents: SharedFlow<HomeError> = _errorEvents.asSharedFlow()

    // Не-ошибочные уведомления (например, «доска экспортирована»). messageResId —
    // ресурс, строка резолвится на стороне UI, как в HomeError.
    private val _infoEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val infoEvents: SharedFlow<Int> = _infoEvents.asSharedFlow()

    private val _shareBoardEvents = MutableSharedFlow<List<File>>(extraBufferCapacity = 1)
    val shareBoardEvents = _shareBoardEvents.asSharedFlow()
    private val _exportReports = MutableSharedFlow<ExportReport>(extraBufferCapacity = 1)
    val exportReports = _exportReports.asSharedFlow()
    private val transferring = MutableStateFlow(false)
    val transferInProgress: StateFlow<Boolean> = transferring

    private val errorHandler = CoroutineExceptionHandler { _, throwable ->
        _errorEvents.tryEmit(HomeError(R.string.error_operation_failed, throwable))
    }

    // flatMapLatest отменяет прошлую подписку на БД: без него при смене фильтра копились бы живые коллекторы
    private val boardsFlow = _selectedFilter.flatMapLatest { filter ->
        when (filter) {
            FolderFilter.All -> repository.observeAllBoards()
            FolderFilter.Unassigned -> repository.observeUnassignedBoards()
            is FolderFilter.Custom -> repository.observeBoardsByFolder(filter.folderId)
        }.map { boards -> filter to boards }
    }

    // Фильтр приходит вместе со списком, иначе смена папки выглядит как перенос досок.
    private val contentState: StateFlow<HomeUiState> = combine(
        repository.observeFolders(),
        boardsFlow,
        _searchQuery,
        _sortOrder
    ) { folders, (filter, boards), query, sortOrder ->
        // Папку могли удалить или переименовать извне: без сверки фильтр останется указывать на несуществующий id
        val syncedFilter = if (filter is FolderFilter.Custom) {
            val actualFolder = folders.find { it.id == filter.folderId }
            if (actualFolder != null) {
                FolderFilter.Custom(actualFolder.id, actualFolder.name)
            } else {
                FolderFilter.All
            }
        } else {
            filter
        }

        // Поиск — подстрока без нормализации: «ё» не считается «е», замена регистра не спасает
        val filteredBoards = if (query.isBlank()) {
            boards
        } else {
            val q = query.trim()
            boards.filter { it.title.contains(q, ignoreCase = true) }
        }

        HomeUiState(
            folders = folders,
            boards = filteredBoards.sortedForDisplay(sortOrder),
            // Скрытые поиском доски тоже могут оставаться в выделении.
            pinnedIds = boards.filter { it.isPinned }.mapTo(mutableSetOf()) { it.id },
            selectedFilter = syncedFilter,
            searchQuery = query,
            sortOrder = sortOrder
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    val uiState: StateFlow<HomeUiState> = combine(contentState, selection) { state, selected ->
        state.copy(selection = selected)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    // Глобальные настройки приложения (переключаемые фичи).
    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun selectBoardGrid(grid: BoardGridSize) {
        viewModelScope.launch(errorHandler) { settingsStore.setBoardGrid(grid) }
    }

    fun setScribbleEraseEnabled(enabled: Boolean) {
        viewModelScope.launch(errorHandler) { settingsStore.setScribbleEraseEnabled(enabled) }
    }

    fun setAirSelectDeleteEnabled(enabled: Boolean) {
        viewModelScope.launch(errorHandler) { settingsStore.setAirSelectDeleteEnabled(enabled) }
    }

    fun selectFilter(filter: FolderFilter) {
        val current = _selectedFilter.value
        val sameFolder = current is FolderFilter.Custom && filter is FolderFilter.Custom &&
            current.folderId == filter.folderId
        if (current != filter && !sameFolder) clearSelection()
        _selectedFilter.value = filter
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectSortOrder(order: BoardSortOrder) {
        _sortOrder.value = order
    }

    // --- Multi-select: доски и папки ---
    //
    // Долгое нажатие включает режим выделения и выбирает объект. Пока режим
    // активен, одиночный клик по другому объекту переключает его выделение
    // (без долгого нажатия); клик мимо (clearSelection) снимает всё и выходит.

    // Долгое нажатие или клик в режиме выделения — один и тот же вход.
    fun toggleBoardSelection(boardId: Long) {
        val ids = selection.value.boardIds.toggle(boardId)
        selection.value = if (ids.isEmpty()) HomeSelection.None else HomeSelection.Boards(ids)
    }

    fun toggleFolderSelection(folderId: Long) {
        val ids = selection.value.folderIds.toggle(folderId)
        selection.value = if (ids.isEmpty()) HomeSelection.None else HomeSelection.Folders(ids)
    }

    fun clearSelection() {
        selection.value = HomeSelection.None
    }

    // Удаляет выделенные доски; если удаляемая доска была в фокусе — отпускаем.
    fun deleteSelectedBoards() {
        val selected = selection.value
        val ids = selected.boardIds
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.deleteBoards(ids)
            if (selection.value == selected) clearSelection()
        }
    }

    // Переносит все выделенные доски в папку (null — «без папки»).
    fun moveSelectedBoardsToFolder(targetFolderId: Long?) {
        val selected = selection.value
        val ids = selected.boardIds
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.moveBoardsToFolder(ids, targetFolderId)
            if (selection.value == selected) clearSelection()
        }
    }

    // Закрепляет/открепляет все выделенные доски одним жестом.
    fun pinSelectedBoards(isPinned: Boolean) {
        val selected = selection.value
        val ids = selected.boardIds
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.setBoardsPinned(ids, isPinned)
            // Не снимаем выделение: пин — быстрая метка, можно продолжить выбирать.
        }
    }

    // Удаляет выделенные папки; их доски перейдут в «без папки» (FK SET_NULL).
    fun deleteSelectedFolders() {
        val selected = selection.value
        val ids = selected.folderIds
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.deleteFolders(ids)
            val filter = _selectedFilter.value
            if (filter is FolderFilter.Custom && filter.folderId in ids) {
                selectFilter(FolderFilter.All)
            }
            if (selection.value == selected) clearSelection()
        }
    }

    fun createFolder(name: String, colorArgb: Int? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            val newId = repository.createFolder(trimmed, colorArgb)
            repository.observeFolders()
                .first { list -> list.any { it.id == newId } }
            selectFilter(FolderFilter.Custom(newId, trimmed))
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.renameFolder(folderId, trimmed)
        }
    }

    fun deleteFolder(folderId: Long) {
        viewModelScope.launch(errorHandler) {
            repository.deleteFolder(folderId)
            val current = _selectedFilter.value
            if (current is FolderFilter.Custom && current.folderId == folderId) {
                selectFilter(FolderFilter.All)
            }
        }
    }

    // Создаёт доску с явным названием и сразу открывает её.
    fun createAndOpenBoard(title: String) {
        viewModelScope.launch(errorHandler) {
            val boardId = createBoardInternal(title)
            _openBoardEvents.tryEmit(OpenBoardEvent(boardId, title))
        }
    }

    // Атомарная вставка: источник истины для folderId из текущего фильтра.
    private suspend fun createBoardInternal(title: String): Long {
        val targetFolderId = (_selectedFilter.value as? FolderFilter.Custom)?.folderId
        return repository.createBoard(title = title, folderId = targetFolderId)
    }

    fun renameBoard(boardId: Long, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            repository.renameBoard(boardId, trimmed)
        }
    }

    fun moveBoardToFolder(boardId: Long, targetFolderId: Long?) {
        viewModelScope.launch(errorHandler) {
            repository.moveBoardToFolder(boardId, targetFolderId)
        }
    }

    fun setBoardPinned(boardId: Long, isPinned: Boolean) {
        viewModelScope.launch(errorHandler) {
            repository.setBoardPinned(boardId, isPinned)
        }
    }

    fun deleteBoard(boardId: Long) {
        viewModelScope.launch(errorHandler) {
            repository.deleteBoard(boardId)
        }
    }

    // --- Импорт/экспорт досок ---

    // Экспортирует доску в URI, выбранный системным пикером (SAF). Успех — info-событие,
    // провал — errorEvents с точным сообщением по BoardTransferError.
    fun exportBoard(boardId: Long, destinationUri: Uri) {
        viewModelScope.launch(errorHandler) {
            when (val result = boardTransfer.exportBoard(boardId, destinationUri)) {
                is BoardExportResult.Success ->
                    _infoEvents.tryEmit(R.string.export_board_success)
                is BoardExportResult.Failed ->
                    _errorEvents.tryEmit(HomeError(result.error.messageResId()))
            }
        }
    }

    // Импортирует доску из выбранного файла как новую доску в текущую папку.
    // При успехе открывает её (openBoardEvents), при провале — точная ошибка.
    fun importBoard(sourceUri: Uri) {
        val targetFolderId = (_selectedFilter.value as? FolderFilter.Custom)?.folderId
        viewModelScope.launch(errorHandler) {
            when (val result = boardTransfer.importBoard(sourceUri, targetFolderId)) {
                is BoardImportResult.Success ->
                    _openBoardEvents.tryEmit(OpenBoardEvent(result.boardId))
                is BoardImportResult.Failed ->
                    _errorEvents.tryEmit(HomeError(result.error.messageResId()))
            }
        }
    }

    private fun launchTransfer(block: suspend () -> Unit) {
        if (!transferring.compareAndSet(false, true)) return
        viewModelScope.launch(errorHandler) {
            try {
                block()
            } finally {
                transferring.value = false
            }
        }
    }

    // Поиск может скрыть часть выделения. Берём названия по зафиксированным id.
    private suspend fun fileNames(ids: Set<Long>): Map<Long, String> {
        val boards = repository.observeAllBoards().first().associateBy { it.id }
        val used = mutableSetOf<String>()
        return buildMap {
            for (id in ids) {
                val board = boards[id] ?: continue
                val original = boardFileName(board.title)
                var name = original
                var number = 2
                while (!used.add(name.lowercase())) {
                    name = "${original.removeSuffix(".infcanvas")} (${number++}).infcanvas"
                }
                put(id, name)
            }
        }
    }

    fun shareBoards(ids: Set<Long>, cacheDir: File) {
        if (ids.isEmpty()) return
        launchTransfer {
            val names = fileNames(ids)
            if (names.size != ids.size) {
                _errorEvents.emit(HomeError(R.string.error_transfer_board_not_found))
                return@launchTransfer
            }
            val dir = createShareDirectory(cacheDir)
            val files = mutableListOf<File>()
            for ((id, name) in names) {
                val file = File(dir, name)
                when (val result = boardTransfer.exportBoard(id, file)) {
                    is BoardExportResult.Success -> files.add(file)
                    is BoardExportResult.Failed -> {
                        _errorEvents.emit(HomeError(result.error.messageResId()))
                        return@launchTransfer
                    }
                }
            }
            _shareBoardEvents.emit(files)
        }
    }

    fun exportBoards(ids: Set<Long>, folder: BoardExportFolder) {
        if (ids.isEmpty()) return
        launchTransfer {
            var saved = 0
            for ((id, name) in fileNames(ids)) {
                try {
                    if (folder.write(boardTransfer, id, name) is BoardExportResult.Success) saved++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Сбой одного документа не должен прерывать экспорт остальных.
                }
            }
            _exportReports.emit(ExportReport(saved, ids.size))
        }
    }
}

internal data class ExportReport(val saved: Int, val total: Int)

private fun BoardTransferError.messageResId(): Int = when (this) {
    BoardTransferError.BOARD_NOT_FOUND -> R.string.error_transfer_board_not_found
    BoardTransferError.UNSUPPORTED_VERSION -> R.string.error_transfer_unsupported_version
    BoardTransferError.CORRUPTED_FILE -> R.string.error_transfer_corrupted
    BoardTransferError.IO_ERROR -> R.string.error_transfer_io
}
