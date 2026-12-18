package com.infinitecanvas.board.presentation.screen.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.presentation.screen.home.pane.BoardActions
import com.infinitecanvas.board.presentation.screen.home.pane.SelectionBar
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.board.testing.FakeBoardRepository
import com.infinitecanvas.board.testing.FakeBoardTransfer
import com.infinitecanvas.feature.home.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun board(id: Long, title: String, folderId: Long? = null) = BoardSummary(
        id = id,
        folderId = folderId,
        title = title,
        updatedAt = 0L,
        thumbnailPath = null,
        strokesCount = 0,
    )

    private fun folder(id: Long = 7L, name: String = "Work") = Folder(
        id = id,
        name = name,
        sortOrder = 0,
        createdAt = 0L,
    )

    private fun setHomeScreen(vm: HomeViewModel, onOpenSettings: () -> Unit = {}, onOpenBoard: (Long) -> Unit = {}) {
        composeRule.setContent {
            InfCanvasTheme {
                HomeScreen(viewModel = vm, onOpenSettings = onOpenSettings, onOpenBoard = onOpenBoard)
            }
        }
        // StateFlow-цепочка (combine + stateIn) эмитит асинхронно на Main.
        // waitForIdle дожидается, пока Compose применит финальное состояние.
        composeRule.waitForIdle()
    }

    @Test
    fun previewTransitionUsesBoardIdEvenForIdenticalTitles() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(11, "Same"), board(22, "Same"))
        }
        composeRule.setContent {
            InfCanvasTheme {
                HomeRoute(
                    repo, FakeAppSettingsStore(), FakeBoardTransfer(),
                    onOpenSettings = {}, onOpenBoard = {},
                    previewModifier = { Modifier.testTag("preview-$it") }
                )
            }
        }
        val first = composeRule.onNodeWithTag("preview-11", useUnmergedTree = true).fetchSemanticsNode()
        val second = composeRule.onNodeWithTag("preview-22", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(first.boundsInRoot != second.boundsInRoot)
        assertEquals(1.6f, first.boundsInRoot.width / first.boundsInRoot.height, 0.02f)
    }

    @Test
    @Suppress("DEPRECATION")
    fun sharingGrantsReadAccessToEveryAttachment() {
        val uris = listOf(Uri.parse("content://test/a"), Uri.parse("content://test/b"))
        val intent = boardShareIntent(uris)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
        assertEquals(uris, intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(uris, List(2) { intent.clipData!!.getItemAt(it).uri })
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val single = boardShareIntent(uris.take(1))
        assertEquals(Intent.ACTION_SEND, single.action)
        assertEquals(uris.first(), single.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
    }

    private fun openFolders() {
        val label = context.getString(R.string.action_open_folders)
        if (composeRule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithContentDescription(label).performClick()
        }
    }

    private fun dragAfterHold(from: String, to: String) {
        val start = composeRule.onNodeWithText(from).fetchSemanticsNode().boundsInRoot.center
        val end = composeRule.onNodeWithText(to).fetchSemanticsNode().boundsInRoot.center
        composeRule.onRoot().performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
            moveTo(end)
            up()
        }
        composeRule.waitForIdle()
    }

    @Test
    fun tappingFolderOpensItAndClearsBoardSelection() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder())
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        setHomeScreen(vm)
        openFolders()
        composeRule.onNodeWithText("Work").performClick()
        composeRule.waitForIdle()
        assertEquals(HomeSelection.None, vm.uiState.value.selection)
        assertEquals(FolderFilter.Custom(7, "Work"), vm.uiState.value.selectedFilter)
    }

    @Test
    fun tappingBoardOpensItAndClearsFolderSelection() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder())
            allBoardsFlow.value = listOf(board(1, "Alpha"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleFolderSelection(7)
        var opened: Long? = null
        setHomeScreen(vm) { opened = it }
        composeRule.onNodeWithText("Alpha").performClick()
        composeRule.waitForIdle()
        assertEquals(1L, opened)
        assertEquals(HomeSelection.None, vm.uiState.value.selection)
    }

    @Test
    fun gridMenuChangesColumnsAndKeepsSelection() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..4L).map { board(it, "B$it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleBoardSelection(1)
        setHomeScreen(vm)
        for (columns in listOf(4, 3, 2)) {
            composeRule.onNodeWithContentDescription(context.getString(R.string.action_board_grid)).performClick()
            composeRule.onNodeWithText(context.getString(R.string.boards_in_row, columns)).performClick()
            val positions = (1..columns).map {
                composeRule.onNodeWithText("B$it").fetchSemanticsNode().boundsInRoot
            }
            assertEquals(columns, positions.map { it.left }.distinct().size)
            assertEquals(1, positions.map { it.top }.distinct().size)
            if (columns < 4) {
                val next = composeRule.onNodeWithText("B${columns + 1}").fetchSemanticsNode().boundsInRoot
                assertTrue(next.top > positions.first().top)
            }
            assertEquals(setOf(1L), vm.uiState.value.selectedBoardIds)
        }
    }

    @Test
    fun fourColumnsOnPhoneKeepTitlesAndBoardActionsVisible() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..4L).map { board(it, "B$it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        composeRule.setContent {
            InfCanvasTheme {
                Box(Modifier.width(360.dp)) { HomeScreen(vm) {} }
            }
        }
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_board_grid)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.boards_in_row, 4)).performClick()
        composeRule.onNodeWithText("B4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription(context.getString(R.string.action_board_options))[3].performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_rename)).assertIsDisplayed()
    }

    @Test
    fun sortMenuShowsActiveOptionAndSortsByTitle() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Beta"), board(2, "Alpha"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        val sort = composeRule.onNodeWithContentDescription(context.getString(R.string.action_sort))
        sort.performClick()
        composeRule.onNodeWithText(context.getString(R.string.sort_updated_desc)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.sort_title_asc)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(2L, 1L), vm.uiState.value.boards.map { it.id }) }
        sort.performClick()
        composeRule.onNodeWithText(context.getString(R.string.sort_title_asc)).assertIsSelected()
    }

    @Test
    fun pinnedAndOtherBoardsHaveSeparateSectionsWithContinuousSelection() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta").copy(isPinned = true))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        composeRule.onNodeWithText(context.getString(R.string.pinned_boards)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.other_boards)).assertIsDisplayed()
        dragAfterHold("Beta", "Alpha")
        assertEquals(setOf(1L, 2L), vm.uiState.value.selectedBoardIds)
    }

    @Test
    fun unpinAllWorksForPinnedAndMixedSelection() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta")).map { it.copy(isPinned = true) }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleBoardSelection(1)
        vm.toggleBoardSelection(2)
        setHomeScreen(vm)
        val pin = context.getString(R.string.action_pin_selected)
        val unpin = context.getString(R.string.action_unpin_selected)
        composeRule.onNodeWithContentDescription(pin).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(unpin).performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(1L to false, 2L to false), repo.pinnedBoards)
            assertEquals(setOf(1L, 2L), vm.uiState.value.selectedBoardIds)
            repo.allBoardsFlow.value = listOf(board(1, "Alpha").copy(isPinned = true), board(2, "Beta"))
        }
        composeRule.onNodeWithContentDescription(pin).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(unpin).assertIsDisplayed()
    }

    @Test
    fun moveBoardUsesSelectedDestination() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder().copy(colorArgb = 0xff286099.toInt()), folder(8, "Ideas"))
            allBoardsFlow.value = listOf(board(1, "Alpha"))
        }
        setHomeScreen(HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer()))
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_board_options)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_move_to_folder)).performClick()
        composeRule.onNode(hasText("Work") and hasAnyAncestor(isDialog())).performClick().assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.action_move_selected)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L to 7L), repo.movedBoards) }
    }

    @Test
    fun createFolderPreviewsAndSavesChosenColor() {
        val repo = FakeBoardRepository()
        setHomeScreen(HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer()))
        openFolders()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_create_folder)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_create)).assertIsNotEnabled()
        composeRule.onNodeWithContentDescription(context.getString(R.string.folder_color_default)).assertIsSelected()
        composeRule.onNodeWithContentDescription(context.getString(R.string.folder_color_blue)).performClick().assertIsSelected()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Study")
        composeRule.onNodeWithText(context.getString(R.string.action_create)).performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("Study"), repo.createdFolders)
            assertEquals(listOf(0xFF42A5F5.toInt()), repo.createdFolderColors)
        }
    }

    @Test
    fun boardMenuOpensRenameAndClosesPopup() {
        val repo = FakeBoardRepository().apply { allBoardsFlow.value = listOf(board(1, "Alpha")) }
        setHomeScreen(HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer()))
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_board_options)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_pin_board)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_rename)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_rename_board_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_pin_board)).assertDoesNotExist()
        val field = composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        field.performTextReplacement("  ")
        composeRule.onNodeWithText(context.getString(R.string.action_save)).assertIsNotEnabled()
        field.performTextReplacement("Beta")
        composeRule.onNodeWithText(context.getString(R.string.action_save)).performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L to "Beta"), repo.renamedBoards) }
    }

    @Test
    fun folderMenuRequiresConfirmationBeforeDeleting() {
        val repo = FakeBoardRepository().apply { foldersFlow.value = listOf(folder()) }
        setHomeScreen(HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer()))
        openFolders()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_folder_options)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_delete_folder_title)).assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(repo.deletedFolders.isEmpty()) }
    }

    @Test
    fun libraryMarkKeepsItsAspectRatioAtSidebarWidth() {
        val mark = requireNotNull(context.getDrawable(R.drawable.library_mark))
        val height = 42f * mark.intrinsicHeight / mark.intrinsicWidth
        assertEquals(34f, height, 1f)
    }

    @Test
    fun sidebarOpensSettingsAndFolderCreation() {
        var requests = 0
        val vm = HomeViewModel(FakeBoardRepository(), FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm, onOpenSettings = { requests++ })
        openFolders()
        composeRule.onNodeWithText(context.getString(R.string.library_brand)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_settings)).performClick()
        composeRule.runOnIdle { assertEquals(1, requests) }
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_create_folder)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_new_folder_title)).assertIsDisplayed()
    }

    @Test
    fun compactHeaderOpensSearchAndRestoresCreateAction() {
        val repo = FakeBoardRepository().apply { allBoardsFlow.value = listOf(board(1, "Alpha")) }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        composeRule.setContent {
            InfCanvasTheme {
                Box(Modifier.width(360.dp)) { HomeScreen(vm) {} }
            }
        }
        composeRule.onNodeWithContentDescription(context.getString(R.string.search_boards_hint)).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("missing")
        composeRule.onNodeWithText(context.getString(R.string.empty_search_title)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_clear_search)).performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_new_board)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_new_board_title)).assertIsDisplayed()
    }

    @Test
    fun searchFiltersBoardsAndClearRestoresThem() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        }
        setHomeScreen(HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer()))
        if (composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithContentDescription(context.getString(R.string.search_boards_hint)).performClick()
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("Beta")
        composeRule.onNodeWithText("Alpha").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_clear_search)).performClick()
        composeRule.onNodeWithText("Alpha").assertIsDisplayed()
    }

    @Test
    fun dragAcrossFoldersIncludesSkippedRow() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = (1L..3L).map { folder(it, "Folder $it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        openFolders()
        dragAfterHold("Folder 1", "Folder 3")
        assertEquals(setOf(1L, 2L, 3L), vm.uiState.value.selectedFolderIds)
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_share_board))
            .assertDoesNotExist()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_delete_selected))
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_clear_selection)).performClick()
        composeRule.waitForIdle()
        assertEquals(HomeSelection.None, vm.uiState.value.selection)
    }

    @Test
    fun reversingFolderSwipeRestoresEarlierSelection() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = (1L..4L).map { folder(it, "Folder $it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleFolderSelection(3)
        setHomeScreen(vm)
        openFolders()
        fun center(id: Int) = composeRule.onNodeWithText("Folder $id").fetchSemanticsNode().boundsInRoot.center
        val start = center(1)
        val end = center(4)
        val back = center(2)
        composeRule.onRoot().performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
            moveTo(end)
            moveTo(back)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(setOf(1L, 2L, 3L), vm.uiState.value.selectedFolderIds)
    }

    @Test
    fun folderSwipeAutoScrollsDownAndBackUpWithoutLiftingFinger() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = (1L..80L).map { folder(it, "Folder $it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        openFolders()
        val start = composeRule.onNodeWithText("Folder 1").fetchSemanticsNode().boundsInRoot.center
        val root = composeRule.onRoot()
        root.performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
        }
        composeRule.waitForIdle()
        val list = composeRule.onNode(hasScrollAction() and hasAnyDescendant(hasText("Folder 1")))
            .fetchSemanticsNode().boundsInRoot
        composeRule.mainClock.autoAdvance = false
        try {
            root.performTouchInput { moveTo(start.copy(y = list.bottom - 2f)) }
            composeRule.mainClock.advanceTimeBy(64)
            val initial = vm.uiState.value.selectedFolderIds.size
            composeRule.mainClock.advanceTimeBy(900)
            val extended = vm.uiState.value.selectedFolderIds.size
            root.performTouchInput { moveTo(start.copy(y = list.top + 2f)) }
            composeRule.mainClock.advanceTimeBy(1400)
            root.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(64)
            assertTrue(extended > initial)
            assertEquals(setOf(1L), vm.uiState.value.selectedFolderIds)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun wideSelectionBarShowsAllActionsInOneRow() {
        composeRule.setContent {
            InfCanvasTheme {
                Box(Modifier.width(480.dp)) {
                    SelectionBar(2, {}, {}, BoardActions({}, {}, {}, {}, false))
                }
            }
        }
        val actions = listOf(
            R.string.action_clear_selection, R.string.action_share_board, R.string.action_export_board,
            R.string.action_move_selected, R.string.action_pin_selected, R.string.action_delete_selected
        )
        val rows = actions.map { label ->
            composeRule.onNodeWithContentDescription(context.getString(label))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y
        }
        assertEquals(1, rows.distinct().size)
    }

    @Test
    fun narrowSelectionBarKeepsActionsAccessibleInOverflow() {
        var moved = false
        composeRule.setContent {
            InfCanvasTheme {
                Box(Modifier.width(250.dp)) {
                    SelectionBar(
                        count = 2,
                        onClear = {},
                        onDelete = {},
                        boards = BoardActions({}, {}, { moved = true }, {}, false, unpin = {})
                    )
                }
            }
        }
        composeRule.onNodeWithContentDescription(context.getString(R.string.selection_more)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_pin_selected)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_unpin_selected)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_delete_selected)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_move_selected)).performClick()
        composeRule.runOnIdle { assertEquals(true, moved) }
    }

    @Test
    fun draggingBackRestoresBoardWithoutLiftingFinger() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        val first = composeRule.onNodeWithText("Alpha").fetchSemanticsNode().boundsInRoot.center
        val second = composeRule.onNodeWithText("Beta").fetchSemanticsNode().boundsInRoot.center
        composeRule.onRoot().performTouchInput {
            down(first)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
            moveTo(second)
            moveTo(first)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(setOf(1L), vm.uiState.value.selectedBoardIds)
    }

    @Test
    fun holdingAtBottomExtendsSelectionUntilRelease() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..60L).map { board(it, "Card $it") }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        val start = composeRule.onNodeWithText("Card 1").fetchSemanticsNode().boundsInRoot.center
        val grid = composeRule.onNode(hasScrollAction() and hasAnyDescendant(hasText("Card 1")))
            .fetchSemanticsNode().boundsInRoot
        val root = composeRule.onRoot()
        root.performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
        }
        composeRule.mainClock.autoAdvance = false
        try {
            root.performTouchInput { moveTo(start.copy(y = grid.bottom - 2f)) }
            composeRule.mainClock.advanceTimeBy(64)
            val initial = vm.uiState.value.selectedBoardIds.size
            composeRule.mainClock.advanceTimeBy(1600)
            root.performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(64)
            val released = vm.uiState.value.selectedBoardIds
            assertTrue(released.size > initial)
            composeRule.mainClock.advanceTimeBy(800)
            assertEquals(released, vm.uiState.value.selectedBoardIds)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun oneSwipeTogglesBothSelectedAndUnselectedBoards() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.toggleBoardSelection(1)
        setHomeScreen(vm)

        dragAfterHold("Alpha", "Beta")
        assertEquals(setOf(2L), vm.uiState.value.selectedBoardIds)

        dragAfterHold("Alpha", "Beta")
        assertEquals(setOf(1L), vm.uiState.value.selectedBoardIds)
    }

    @Test
    fun dragAcrossBoardsSelectsBoth() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf(board(1, "Alpha"), board(2, "Beta"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)
        dragAfterHold("Alpha", "Beta")
        assertEquals(setOf(1L, 2L), vm.uiState.value.selectedBoardIds)
        composeRule.onNodeWithText(context.getString(R.string.action_move_selected)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.action_pin_selected)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.action_delete_selected)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_share_board))
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_export_board))
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_clear_selection))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(HomeSelection.None, vm.uiState.value.selection)
    }

    @Test
    fun emptyState_noBoardsAtAll_showsAllBoardsTitle() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = emptyList()
            allBoardsFlow.value = emptyList()
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        setHomeScreen(vm)

        composeRule
            .onNodeWithText(context.getString(R.string.empty_boards_title))
            .assertIsDisplayed()
    }

    @Test
    fun emptyState_emptyCustomFolder_showsFolderTitle() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(folder())
            // boardsByFolderFlow[7] по умолчанию = emptyList()
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.selectFilter(FolderFilter.Custom(7, "Work"))
        setHomeScreen(vm)

        composeRule
            .onNodeWithText(context.getString(R.string.empty_folder_title))
            .assertIsDisplayed()
    }

    @Test
    fun emptyState_searchWithNoMatches_showsSearchTitle() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = emptyList()
            allBoardsFlow.value = listOf(board(1, "Alpha"))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        vm.updateSearchQuery("zzz")   // ни одна доска не совпадает
        setHomeScreen(vm)

        composeRule
            .onNodeWithText(context.getString(R.string.empty_search_title))
            .assertIsDisplayed()
        // Подзаголовок другой — убеждаемся, что это именно search-ветка
        composeRule
            .onNodeWithText(context.getString(R.string.empty_search_subtitle))
            .assertIsDisplayed()
    }
}
