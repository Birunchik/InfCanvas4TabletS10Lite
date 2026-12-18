package com.infinitecanvas.board.presentation.screen.home

import android.net.Uri
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardTransferError
import java.io.File
import java.io.IOException
import com.infinitecanvas.board.testing.FakeBoardRepository
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.board.testing.FakeBoardTransfer
import com.infinitecanvas.board.testing.MainDispatcherRule
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun board(id: Long, title: String, folderId: Long? = null) = BoardSummary(
        id = id,
        folderId = folderId,
        title = title,
        updatedAt = 0L,
        thumbnailPath = null,
        strokesCount = 0,
    )

    private fun folder(id: Long, name: String = "Work") = Folder(
        id = id,
        name = name,
        createdAt = 0L,
        sortOrder = 0,
    )

    /**
     * stateIn(WhileSubscribed) не эмитит без активного подписчика:
     * без этого хелпера uiState.value навсегда останется initialValue.
     */
    private fun kotlinx.coroutines.test.TestScope.subscribe(vm: HomeViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect { /* just drain */ }
        }
    }

    @Test
    fun shareSelectedPreparesOneBatchAndResolvesNameCollisions() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "A/B"), board(2, "A:B"), board(3, "Other"))
        }
        val transfer = FakeBoardTransfer()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), transfer)
        val batches = mutableListOf<List<File>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.shareBoardEvents.collect { batches.add(it) }
        }
        vm.shareBoards(setOf(2L, 1L), File("cache"))
        advanceUntilIdle()
        assertEquals(listOf(2L, 1L), transfer.exportFileCalls.map { it.first })
        assertEquals(listOf("A_B.infcanvas", "A_B (2).infcanvas"), batches.single().map { it.name })

        transfer.exportResult = BoardExportResult.Failed(BoardTransferError.IO_ERROR)
        vm.shareBoards(setOf(1L, 2L), File("cache"))
        advanceUntilIdle()
        assertEquals(1, batches.size)
        assertTrue(!vm.transferInProgress.value)
    }

    @Test
    fun folderExportContinuesAfterFailureAndReportsMissingBoards() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "One"), board(2, "Two"), board(3, "Three"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        val reports = mutableListOf<ExportReport>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.exportReports.collect { reports.add(it) }
        }
        val names = mutableListOf<String>()
        vm.exportBoards(setOf(1L, 2L, 3L, 4L)) { _, id, name ->
            names.add(name)
            if (id == 1L) throw IOException()
            if (id == 2L) BoardExportResult.Failed(BoardTransferError.IO_ERROR)
            else BoardExportResult.Success
        }
        advanceUntilIdle()
        assertEquals(listOf("One.infcanvas", "Two.infcanvas", "Three.infcanvas"), names)
        assertEquals(ExportReport(1, 4), reports.single())
    }

    // --- 1. initial state --------------------------------------------------

    @Test
    fun `initial state has empty folders and boards`() = runTest {
        val vm = HomeViewModel(FakeBoardRepository(), FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.folders.isEmpty())
        assertTrue(state.boards.isEmpty())
        assertEquals(FolderFilter.All, state.selectedFilter)
        assertEquals("", state.searchQuery)
    }

    // --- 2. selectFilter switches source ----------------------------------

    @Test
    fun `selectFilter switches boards source`() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "A"), board(2, "B"))
            unassignedBoardsFlow.value = listOf(board(2, "B"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.boards.size)

        vm.selectFilter(FolderFilter.Unassigned)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(FolderFilter.Unassigned, state.selectedFilter)
        assertEquals(listOf("B"), state.boards.map { it.title })
    }

    // --- 3. search filter --------------------------------------------------

    @Test
    fun `search filters boards by title case-insensitive`() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(
                board(1, "Project Alpha"),
                board(2, "project beta"),
                board(3, "Notes"),
            )
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.updateSearchQuery("PROJECT")
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), vm.uiState.value.boards.map { it.id })
        assertEquals("PROJECT", vm.uiState.value.searchQuery)
    }

    // --- 4. sync filter with folder deletion ------------------------------

    @Test
    fun `deleted folder resets filter to All`() = runTest {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder(7, "Work"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        advanceUntilIdle()
        assertEquals(FolderFilter.Custom(7, "Work"), vm.uiState.value.selectedFilter)

        // Папку удалили извне: Room эмитит пустой список
        repo.foldersFlow.value = emptyList()
        advanceUntilIdle()

        assertEquals(FolderFilter.All, vm.uiState.value.selectedFilter)
    }

    // --- 5. createFolder: регрессионный тест (зелёный и сейчас) -----------

    @Test
    fun `createFolder sets Custom filter once folders stream catches up`() = runTest {
        val repo = FakeBoardRepository().apply {
            createFolderResult = { 42L }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.createFolder("Work")
        // Room ещё не эмитил новую папку — combine может откатить фильтр в All.
        // Этот тест не ловит мигание, он фиксирует ЖЕЛАЕМЫЙ финал после эмита.
        repo.foldersFlow.value = listOf(folder(42, "Work"))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(FolderFilter.Custom(42, "Work"), state.selectedFilter)
        assertEquals(listOf("Work"), repo.createdFolders)
    }

    // --- 6. createAndOpenBoard emits one-shot event -----------------------

    @Test
    fun `createAndOpenBoard creates with given title and emits open event`() = runTest {
        val repo = FakeBoardRepository().apply {
            createBoardResult = { _, _ -> 99L }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)

        val received = mutableListOf<OpenBoardEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.openBoardEvents.collect { received += it }
        }

        vm.createAndOpenBoard("My Board")
        advanceUntilIdle()

        assertEquals(listOf(OpenBoardEvent(99L, "My Board")), received)
        // Название уходит в репозиторий как есть (без автоподбора суффикса).
        assertEquals(listOf("My Board" to null), repo.createdBoards)
    }

    @Test
    fun `createAndOpenBoard passes selected folder id`() = runTest {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder(7, "Work"))
            createBoardResult = { _, _ -> 99L }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        advanceUntilIdle()

        vm.createAndOpenBoard("Board 1")
        advanceUntilIdle()

        assertEquals(listOf("Board 1" to 7L), repo.createdBoards)
    }

    // --- 7. spy-проверки мутаций ------------------------------------------

    @Test
    fun `renameBoard trims and forwards to repository`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.renameBoard(5, "  New Name  ")
        advanceUntilIdle()

        assertEquals(listOf(5L to "New Name"), repo.renamedBoards)
    }

    @Test
    fun `renameBoard ignores blank title`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.renameBoard(5, "   ")
        advanceUntilIdle()

        assertTrue(repo.renamedBoards.isEmpty())
    }

    @Test
    fun `moveBoardToFolder forwards nullable target id`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.moveBoardToFolder(5, null)
        advanceUntilIdle()

        assertEquals(listOf(5L to null), repo.movedBoards)
    }

    @Test
    fun `deleteBoard forwards id`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.deleteBoard(5)
        advanceUntilIdle()

        assertEquals(listOf(5L), repo.deletedBoards)
    }

    @Test
    fun `renameFolder trims and forwards`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.renameFolder(7, "  Work  ")
        advanceUntilIdle()

        assertEquals(listOf(7L to "Work"), repo.renamedFolders)
    }

    @Test
    fun `deleteFolder of currently selected folder resets filter`() = runTest {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder(7, "Work"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        advanceUntilIdle()

        vm.deleteFolder(7)
        advanceUntilIdle()

        assertEquals(listOf(7L), repo.deletedFolders)
        assertEquals(FolderFilter.All, vm.uiState.value.selectedFilter)
    }

    @Test
    fun `createFolder does not show boards from folder before folders stream includes it`() = runTest {
        // Регрессия на гонку: после repository.createFolder id уже известен, но Room
        // ещё не эмитил новую папку. В этот момент flatMapLatest уже переключился
        // на observeBoardsByFolder(newId), а syncedFilter в combine откатывает
        // заголовок в All — грид показывает доски папки, заголовок говорит "Все".
        val repo = FakeBoardRepository().apply {
            createFolderResult = { 42L }
            // В папке 42 уже есть доска — она и «просочится» в грид при баге
            boardsByFolderFlow.value = mapOf(42L to listOf(board(1, "Board A")))
            // allBoardsFlow пуст: если фильтр остался All, грид должен быть пуст
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.createFolder("Work")
        advanceUntilIdle()

        // Bug: boards = [Board A] из папки 42, но selectedFilter = All (syncedFilter).
        // Fix: boards = [] — фильтр ещё All, observeAllBoards пуст.
        assertEquals(0, vm.uiState.value.boards.size)

        // Завершаем suspended-корутину createFolder (после фикса она ждёт эмита папки)
        repo.foldersFlow.value = listOf(folder(42, "Work"))
        advanceUntilIdle()

        assertEquals(FolderFilter.Custom(42, "Work"), vm.uiState.value.selectedFilter)
        assertEquals(1, vm.uiState.value.boards.size)
    }
    @Test
    fun `createFolder emits error event on repository failure`() = runTest {
        val repo = FakeBoardRepository().apply {
            createFolderThrows = RuntimeException("DB unavailable")
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)

        val errors = mutableListOf<HomeError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors += it }
        }

        vm.createFolder("Work")
        advanceUntilIdle()

        assertEquals(1, errors.size)
        assertEquals(R.string.error_operation_failed, errors[0].messageResId)
        // Побочные эффекты не выполнились — папка не создана, фильтр не переключён
        assertTrue(repo.createdFolders.isEmpty())
        assertEquals(FolderFilter.All, vm.uiState.value.selectedFilter)
    }

    @Test
    fun `createAndOpenBoard emits error and no open event on failure`() = runTest {
        val repo = FakeBoardRepository().apply {
            createBoardThrows = RuntimeException("DB unavailable")
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)

        val opened = mutableListOf<OpenBoardEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.openBoardEvents.collect { opened += it }
        }
        val errors = mutableListOf<HomeError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors += it }
        }

        vm.createAndOpenBoard("Board")
        advanceUntilIdle()

        assertTrue(opened.isEmpty())          // навигация не должна произойти
        assertEquals(1, errors.size)
        assertTrue(repo.createdBoards.isEmpty())
    }

    // --- 8. sort -----------------------------------------------------------

    @Test
    fun `selectSortOrder reorders boards`() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(
                board(1, "Beta", folderId = null).let { it.copy(updatedAt = 300L) },
                board(2, "Alpha", folderId = null).let { it.copy(updatedAt = 100L) },
                board(3, "Gamma", folderId = null).let { it.copy(updatedAt = 200L) },
            )
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        // Дефолт — по updatedAt desc: Beta(300), Gamma(200), Alpha(100)
        assertEquals(listOf("Beta", "Gamma", "Alpha"), vm.uiState.value.boards.map { it.title })

        vm.selectSortOrder(BoardSortOrder.TITLE_ASC)
        advanceUntilIdle()
        assertEquals(listOf("Alpha", "Beta", "Gamma"), vm.uiState.value.boards.map { it.title })
    }

    @Test
    fun `pinned boards come first under default sort`() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(
                board(1, "A", folderId = null).let { it.copy(updatedAt = 300L, isPinned = false) },
                board(2, "B", folderId = null).let { it.copy(updatedAt = 100L, isPinned = true) },
                board(3, "C", folderId = null).let { it.copy(updatedAt = 200L, isPinned = false) },
            )
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        // Закреплённая "B" первая даже без отдельного пункта сортировки.
        assertEquals(listOf("B", "A", "C"), vm.uiState.value.boards.map { it.title })
    }

    // --- 9. pin ------------------------------------------------------------

    @Test
    fun `setBoardPinned forwards to repository`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())

        vm.setBoardPinned(5, true)
        advanceUntilIdle()

        assertEquals(listOf(5L to true), repo.pinnedBoards)
    }

    // --- 10. multi-select --------------------------------------------------

    @Test
    fun folderSelectionExcludesBoards() {
        val state = HomeUiState(selection = HomeSelection.Folders(setOf(7L)))
        assertTrue(state.selectionMode)
        assertTrue(state.selectedBoardIds.isEmpty())
        assertEquals(setOf(7L), state.selectedFolderIds)
    }

    @Test
    fun `toggleBoardSelection tracks selected ids`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleBoardSelection(1)
        assertEquals(setOf(1L), vm.uiState.value.selectedBoardIds)

        vm.toggleBoardSelection(2)
        assertEquals(setOf(1L, 2L), vm.uiState.value.selectedBoardIds)

        vm.toggleBoardSelection(1)
        assertEquals(setOf(2L), vm.uiState.value.selectedBoardIds)
    }

    @Test
    fun `toggleBoardSelection clears folder selection and vice versa`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleFolderSelection(7)
        assertEquals(setOf(7L), vm.uiState.value.selectedFolderIds)

        vm.toggleBoardSelection(1)
        assertEquals(setOf(1L), vm.uiState.value.selectedBoardIds)
        assertTrue(vm.uiState.value.selectedFolderIds.isEmpty())
    }

    @Test
    fun `selectionMode turns on when selecting and off when set empties`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        // До выделения режим выключен
        assertTrue(!vm.uiState.value.selectionMode)

        vm.toggleBoardSelection(1)
        assertTrue(vm.uiState.value.selectionMode)

        // Повторный тап по единственному выделенному снимает его и выходит из режима
        vm.toggleBoardSelection(1)
        assertTrue(vm.uiState.value.selectedBoardIds.isEmpty())
        assertTrue(!vm.uiState.value.selectionMode)
    }

    @Test
    fun `clearSelection exits selection mode`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        assertTrue(vm.uiState.value.selectionMode)

        vm.clearSelection()
        assertTrue(vm.uiState.value.selectedBoardIds.isEmpty())
        assertTrue(!vm.uiState.value.selectionMode)
    }

    @Test
    fun `deleteSelectedBoards deletes selected ids and clears selection`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        vm.deleteSelectedBoards()
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), repo.deletedBoards.sorted())
        assertTrue(vm.uiState.value.selectedBoardIds.isEmpty())
    }

    @Test
    fun `deleteSelectedFolders resets filter if selected folder is active`() = runTest {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder(7, "Work"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        advanceUntilIdle()

        vm.toggleFolderSelection(7)
        vm.deleteSelectedFolders()
        advanceUntilIdle()

        assertEquals(listOf(7L), repo.deletedFolders)
        assertEquals(FolderFilter.All, vm.uiState.value.selectedFilter)
    }

    // --- 11. createFolder with color --------------------------------------

    @Test
    fun `createFolder forwards color`() = runTest {
        val repo = FakeBoardRepository().apply {
            createFolderResult = { 42L }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.createFolder("Work", 0xFF112233.toInt())
        repo.foldersFlow.value = listOf(folder(42, "Work"))
        advanceUntilIdle()

        assertEquals(listOf("Work"), repo.createdFolders)
        assertEquals(listOf(0xFF112233.toInt()), repo.createdFolderColors)
    }

    // --- 12. batch actions (move / pin selected boards) -------------------

    @Test
    fun `moveSelectedBoardsToFolder moves all selected and clears selection`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        vm.moveSelectedBoardsToFolder(7L)
        advanceUntilIdle()

        assertEquals(listOf(1L to 7L, 2L to 7L), repo.movedBoards.sortedBy { it.first })
        assertTrue(vm.uiState.value.selectedBoardIds.isEmpty())
        assertTrue(!vm.uiState.value.selectionMode)
    }

    @Test
    fun `pin actions include selected boards hidden by search`() = runTest {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha").copy(isPinned = true), board(2, "Beta"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        vm.updateSearchQuery("Beta")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canPin && vm.uiState.value.canUnpin)

        vm.pinSelectedBoards(false)
        advanceUntilIdle()
        assertEquals(listOf(1L to false, 2L to false), repo.pinnedBoards)
        assertEquals(setOf(1L, 2L), vm.uiState.value.selectedBoardIds)

        repo.allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canPin && !vm.uiState.value.canUnpin)
    }

    @Test
    fun `pinSelectedBoards pins all selected and keeps selection`() = runTest {
        val repo = FakeBoardRepository()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        subscribe(vm)
        advanceUntilIdle()

        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        vm.pinSelectedBoards(true)
        advanceUntilIdle()

        assertEquals(listOf(1L to true, 2L to true), repo.pinnedBoards.sortedBy { it.first })
        // Пин не снимает выделение — можно продолжить выбирать.
        assertTrue(vm.uiState.value.selectedBoardIds.isNotEmpty())
    }

    // --- 9. import (в т.ч. открытие файла извне через ACTION_VIEW) --------

    @Test
    fun `importBoard imports into the selected folder and emits open event`() = runTest {
        val repo = FakeBoardRepository().apply { foldersFlow.value = listOf(folder(7)) }
        val transfer = FakeBoardTransfer()
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), transfer)
        val opened = mutableListOf<Long>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.openBoardEvents.collect { opened.add(it.id) }
        }
        val uri = mockk<Uri>()

        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        vm.importBoard(uri)
        advanceUntilIdle()

        assertEquals(listOf(uri to 7L), transfer.importCalls)
        assertEquals(listOf(1L), opened)
    }

    @Test
    fun `importBoard failure emits the transfer error and no open event`() = runTest {
        val transfer = FakeBoardTransfer().apply {
            importResult = BoardImportResult.Failed(BoardTransferError.IO_ERROR)
        }
        val vm = HomeViewModel(FakeBoardRepository(), FakeAppSettingsStore(), transfer)
        val opened = mutableListOf<Long>()
        val errors = mutableListOf<HomeError>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.openBoardEvents.collect { opened.add(it.id) }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors.add(it) }
        }

        vm.importBoard(mockk())
        advanceUntilIdle()

        assertEquals(1, transfer.importCalls.size)
        assertTrue(opened.isEmpty())
        assertEquals(listOf(R.string.error_transfer_io), errors.map { it.messageResId })
    }
}
