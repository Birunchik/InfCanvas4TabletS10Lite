package com.infinitecanvas.board.presentation.screen.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.sortedForDisplay
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.repository.BoardRepository
import java.io.File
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private fun <T> Set<T>.toggle(value: T): Set<T> =
    if (value in this) this - value else this + value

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
    private val _sortOrder = MutableStateFlow(BoardSortOrder.UPDATED_AT_DESC)
    private val _selectedBoardIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _selectedFolderIds = MutableStateFlow<Set<Long>>(emptySet())
    // Режим выделения: включается долгим нажатием, выключается когда набор пуст
    // или кликом мимо объектов (clearSelection).
    private val _selectionMode = MutableStateFlow(false)

    // Одноразовое событие: SharedFlow, а не StateFlow, иначе повторная навигация при рекомпозиции
    private val _openBoardEvents = MutableSharedFlow<Long>(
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

    // Файл, готовый к передаче через share-sheet. UI подхватывает его, строит
    // ACTION_SEND-интент и открывает системный «Поделиться».
    private val _shareBoardEvents = MutableSharedFlow<File>(extraBufferCapacity = 1)
    val shareBoardEvents: SharedFlow<File> = _shareBoardEvents.asSharedFlow()

    private val errorHandler = CoroutineExceptionHandler { _, throwable ->
        _errorEvents.tryEmit(HomeError(R.string.error_operation_failed, throwable))
    }

    // flatMapLatest отменяет прошлую подписку на БД: без него при смене фильтра копились бы живые коллекторы
    private val boardsFlow = _selectedFilter.flatMapLatest { filter ->
        when (filter) {
            FolderFilter.All -> repository.observeAllBoards()
            FolderFilter.Unassigned -> repository.observeUnassignedBoards()
            is FolderFilter.Custom -> repository.observeBoardsByFolder(filter.folderId)
        }
    }

    // Пять источников данных + два набора выделения. combine на 7 потоков
    // в kotlinx.coroutines нет (перегрузки до 5), поэтому собираем состояние
    // из 5-поточного combine и отдельно добавляем выделение вторым combine.
    private val contentState: StateFlow<HomeUiState> = combine(
        repository.observeFolders(),
        boardsFlow,
        _selectedFilter,
        _searchQuery,
        _sortOrder
    ) { folders, boards, filter, query, sortOrder ->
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
            selectedFilter = syncedFilter,
            searchQuery = query,
            sortOrder = sortOrder
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    val uiState: StateFlow<HomeUiState> = combine(
        contentState,
        _selectedBoardIds,
        _selectedFolderIds,
        _selectionMode
    ) { state, selectedBoardIds, selectedFolderIds, selectionMode ->
        state.copy(
            selectedBoardIds = selectedBoardIds,
            selectedFolderIds = selectedFolderIds,
            selectionMode = selectionMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    // Глобальные настройки приложения (переключаемые фичи).
    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setScribbleEraseEnabled(enabled: Boolean) {
        viewModelScope.launch(errorHandler) { settingsStore.setScribbleEraseEnabled(enabled) }
    }

    fun setAirSelectDeleteEnabled(enabled: Boolean) {
        viewModelScope.launch(errorHandler) { settingsStore.setAirSelectDeleteEnabled(enabled) }
    }

    fun selectFilter(filter: FolderFilter) {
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
        _selectionMode.value = true
        _selectedBoardIds.value = _selectedBoardIds.value.toggle(boardId)
        _selectedFolderIds.value = emptySet()
        // Если набор опустел (повторный тап снял единственный) — выходим из режима.
        if (_selectedBoardIds.value.isEmpty()) {
            _selectionMode.value = false
        }
    }

    fun toggleFolderSelection(folderId: Long) {
        _selectionMode.value = true
        _selectedFolderIds.value = _selectedFolderIds.value.toggle(folderId)
        _selectedBoardIds.value = emptySet()
        if (_selectedFolderIds.value.isEmpty()) {
            _selectionMode.value = false
        }
    }

    fun clearSelection() {
        _selectedBoardIds.value = emptySet()
        _selectedFolderIds.value = emptySet()
        _selectionMode.value = false
    }

    // Удаляет выделенные доски; если удаляемая доска была в фокусе — отпускаем.
    fun deleteSelectedBoards() {
        val ids = _selectedBoardIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            ids.forEach { repository.deleteBoard(it) }
            _selectedBoardIds.value = emptySet()
            _selectionMode.value = false
        }
    }

    // Переносит все выделенные доски в папку (null — «без папки»).
    fun moveSelectedBoardsToFolder(targetFolderId: Long?) {
        val ids = _selectedBoardIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            ids.forEach { repository.moveBoardToFolder(it, targetFolderId) }
            _selectedBoardIds.value = emptySet()
            _selectionMode.value = false
        }
    }

    // Закрепляет/открепляет все выделенные доски одним жестом.
    fun pinSelectedBoards(isPinned: Boolean) {
        val ids = _selectedBoardIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            ids.forEach { repository.setBoardPinned(it, isPinned) }
            // Не снимаем выделение: пин — быстрая метка, можно продолжить выбирать.
        }
    }

    // Удаляет выделенные папки; их доски перейдут в «без папки» (FK SET_NULL).
    fun deleteSelectedFolders() {
        val ids = _selectedFolderIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            ids.forEach { repository.deleteFolder(it) }
            val filter = _selectedFilter.value
            if (filter is FolderFilter.Custom && filter.folderId in ids) {
                _selectedFilter.value = FolderFilter.All
            }
            _selectedFolderIds.value = emptySet()
            _selectionMode.value = false
        }
    }

    fun createFolder(name: String, colorArgb: Int? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(errorHandler) {
            val newId = repository.createFolder(trimmed, colorArgb)
            repository.observeFolders()
                .first { list -> list.any { it.id == newId } }
            _selectedFilter.value = FolderFilter.Custom(newId, trimmed)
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
                _selectedFilter.value = FolderFilter.All
            }
        }
    }

    // Создаёт доску с явным названием и сразу открывает её.
    fun createAndOpenBoard(title: String) {
        viewModelScope.launch(errorHandler) {
            val boardId = createBoardInternal(title)
            _openBoardEvents.tryEmit(boardId)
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
                    _openBoardEvents.tryEmit(result.boardId)
                is BoardImportResult.Failed ->
                    _errorEvents.tryEmit(HomeError(result.error.messageResId()))
            }
        }
    }

    // Экспортирует доску в локальный файл для «Поделиться». Файл создаёт UI
    // (знает cacheDir и имя), ViewModel пишет контент и по успеху эмитит
    // shareBoardEvents — UI открывает share-sheet.
    fun shareBoard(boardId: Long, destinationFile: File) {
        viewModelScope.launch(errorHandler) {
            when (val result = boardTransfer.exportBoard(boardId, destinationFile)) {
                is BoardExportResult.Success ->
                    _shareBoardEvents.tryEmit(destinationFile)
                is BoardExportResult.Failed ->
                    _errorEvents.tryEmit(HomeError(result.error.messageResId()))
            }
        }
    }
}

private fun BoardTransferError.messageResId(): Int = when (this) {
    BoardTransferError.BOARD_NOT_FOUND -> R.string.error_transfer_board_not_found
    BoardTransferError.UNSUPPORTED_VERSION -> R.string.error_transfer_unsupported_version
    BoardTransferError.CORRUPTED_FILE -> R.string.error_transfer_corrupted
    BoardTransferError.IO_ERROR -> R.string.error_transfer_io
}