package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.presentation.screen.home.sidebar.FolderSidebarContent
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.board.testing.FakeBoardRepository
import com.infinitecanvas.board.testing.FakeBoardTransfer
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BoardGridMotionTest {
    @get:Rule
    val rule = createComposeRule(
        config = ComposeUiTestConfig(effectContext = object : MotionDurationScale {
            override val scaleFactor = 0f
        })
    )

    @Test
    fun folderRowsSlideIntoPlaceAfterInsertionAndGroupDeletion() {
        val original = (1L..4L).map { Folder(it, "Folder $it") }
        val folders = androidx.compose.runtime.mutableStateOf(original)
        rule.setContent {
            InfCanvasTheme {
                FolderSidebarContent(
                    folders.value, FolderFilter.All, emptySet(), {}, {}, {}, {}, {}, {}, {}, {}
                )
            }
        }
        rule.waitForIdle()
        fun top(id: Long) = rule.onNodeWithText("Folder $id").fetchSemanticsNode().boundsInRoot.top
        val first = top(1)
        val second = top(2)
        val third = top(3)
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { folders.value = listOf(Folder(5L, "Folder 5")) + original }
        rule.mainClock.advanceTimeBy(160)
        assertTrue(top(2) > second && top(2) < third)
        assertTrue(top(5) > first)
        rule.mainClock.advanceTimeBy(320)
        assertEquals(first, top(5))
        assertEquals(third, top(2))
        rule.runOnIdle { folders.value = original.drop(1) }
        rule.mainClock.advanceTimeBy(160)
        assertTrue(top(2) > first && top(2) < third)
        rule.onNodeWithText("Folder 1", useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(320)
        assertEquals(first, top(2))
        rule.onNodeWithText("Folder 1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun newlyCreatedFolderScrollsIntoView() {
        val folders = androidx.compose.runtime.mutableStateOf((1L..60L).map { Folder(it, "Folder $it") })
        val filter = androidx.compose.runtime.mutableStateOf<FolderFilter>(FolderFilter.All)
        rule.setContent {
            InfCanvasTheme {
                FolderSidebarContent(
                    folders.value, filter.value, emptySet(), {}, {}, {}, {}, {}, {}, {}, {}
                )
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { folders.value += Folder(61L, "New folder") }
        rule.runOnIdle { filter.value = FolderFilter.Custom(61L, "New folder") }
        rule.onNodeWithText("New folder").assertIsDisplayed()
    }

    @Test
    fun sectionsSlideInAndRetirePreviousContentEvenWhenInterrupted() {
        val repo = FakeBoardRepository().apply {
            foldersFlow.value = listOf(Folder(7L, "Work"), Folder(8L, "Empty"))
            allBoardsFlow.value = listOf(BoardSummary(1L, null, "All", 1L, null, 0))
            unassignedBoardsFlow.value = listOf(BoardSummary(2L, null, "Free", 1L, null, 0))
            boardsByFolderFlow.value = mapOf(7L to listOf(BoardSummary(3L, 7L, "Notes", 1L, null, 0)))
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent { InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } } }
        rule.waitForIdle()
        fun top(title: String) = rule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
        val finalTop = top("All")
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { vm.selectFilter(FolderFilter.Unassigned) }
        rule.mainClock.advanceTimeBy(112)
        assertTrue(top("Free") > finalTop)
        rule.onNodeWithText("All").assertDoesNotExist()
        rule.runOnIdle { vm.selectFilter(FolderFilter.Custom(7L, "Work")) }
        rule.mainClock.advanceTimeBy(128)
        assertTrue(top("Notes") > finalTop)
        rule.mainClock.advanceTimeBy(300)
        assertEquals(finalTop, top("Notes"))
        rule.onNodeWithText("Free").assertDoesNotExist()
        rule.runOnIdle { vm.selectFilter(FolderFilter.Custom(8L, "Empty")) }
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("Notes").assertDoesNotExist()
        rule.runOnIdle { vm.selectFilter(FolderFilter.All) }
        rule.mainClock.advanceTimeBy(400)
        assertEquals(finalTop, top("All"))
    }

    @Test
    fun creatingBoardOpensEditorAfterExistingCardsMove() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..3L).map { BoardSummary(it, null, "Board $it", 4L - it, null, 0) }
            createBoardResult = { title, folder ->
                allBoardsFlow.value += BoardSummary(4L, folder, title, 5L, null, 0)
                4L
            }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        val opened = mutableListOf<Long>()
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) { opened += it } } }
        }
        rule.waitForIdle()
        fun left(id: Long) = rule.onNodeWithText("Board $id").fetchSemanticsNode().boundsInRoot.left
        val first = left(1)
        val second = left(2)
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { vm.createAndOpenBoard("Board 4") }
        rule.mainClock.advanceTimeBy(160)
        assertTrue(left(1) > first && left(1) < second)
        rule.runOnIdle { assertTrue(opened.isEmpty()) }
        rule.mainClock.advanceTimeBy(320)
        assertEquals(first, left(4))
        assertEquals(second, left(1))
        rule.runOnIdle { assertEquals(listOf(4L), opened) }
    }

    @Test
    fun movingBoardsReordersAllBoardsAndClosesGapsInUnassigned() {
        val boards = (1L..4L).map { BoardSummary(it, null, "Board $it", 5L - it, null, 0) }
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = boards
            unassignedBoardsFlow.value = boards
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        fun top() = rule.onNodeWithText("Board 3").fetchSemanticsNode().boundsInRoot.top
        val start = top()
        rule.mainClock.autoAdvance = false
        for (inFolder in listOf(false, true)) {
            if (inFolder) {
                rule.runOnIdle { vm.selectFilter(FolderFilter.Unassigned) }
                rule.mainClock.advanceTimeBy(480)
            }
            rule.runOnIdle {
                if (inFolder) repo.unassignedBoardsFlow.value = boards.drop(2)
                else repo.allBoardsFlow.value = boards.map {
                    if (it.id >= 3L) it.copy(folderId = 7L, updatedAt = 10L) else it
                }
            }
            rule.mainClock.advanceTimeBy(160)
            val middle = top()
            rule.mainClock.advanceTimeBy(320)
            assertTrue("move: $start → $middle → ${top()}", middle < start && middle > top())
        }
    }

    @Test
    fun singleAndGroupDeletionCloseGapsAcrossRowsWithSystemAnimationsOff() {
        val repo = FakeBoardRepository()
        val boards = (1L..6L).map { BoardSummary(it, null, "Board $it", 7L - it, null, 0) }
        repo.allBoardsFlow.value = boards
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        fun bounds(id: Long) = rule.onNodeWithText("Board $id").fetchSemanticsNode().boundsInRoot
        val first = bounds(1)
        val second = bounds(2)
        val third = bounds(3)
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { repo.allBoardsFlow.value = boards.drop(1) }
        rule.mainClock.advanceTimeBy(160)
        val sliding = bounds(2)
        val wrapping = bounds(3)
        assertTrue(sliding.left > first.left && sliding.left < second.left)
        assertTrue(wrapping.top > first.top && wrapping.top < third.top)
        rule.mainClock.advanceTimeBy(320)
        assertTrue(bounds(2).topLeft == first.topLeft)
        assertTrue(bounds(3).topLeft == second.topLeft)

        rule.runOnIdle { repo.allBoardsFlow.value = boards.drop(3) }
        rule.mainClock.advanceTimeBy(160)
        for (id in 4L..5L) assertTrue(bounds(id).top > first.top && bounds(id).top < third.top)
        rule.mainClock.advanceTimeBy(320)
        assertTrue(bounds(4).topLeft == first.topLeft)
        assertTrue(bounds(5).topLeft == second.topLeft)
        rule.runOnIdle { repo.allBoardsFlow.value = emptyList() }
        rule.mainClock.advanceTimeBy(480)
        rule.onNodeWithText("Board 4").assertDoesNotExist()
    }

    @Test
    fun deletingLastPinnedBoardMovesOtherBoardsIntoFirstRow() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..3L).map {
                BoardSummary(it, null, "Board $it", 4L - it, null, 0, it == 1L)
            }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        fun top(id: Long) = rule.onNodeWithText("Board $id").fetchSemanticsNode().boundsInRoot.top
        val target = top(1)
        val start = top(2)
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { repo.allBoardsFlow.value = repo.allBoardsFlow.value.drop(1) }
        rule.mainClock.advanceTimeBy(160)
        assertTrue(top(2) > target && top(2) < start)
        rule.mainClock.advanceTimeBy(320)
        assertTrue(kotlin.math.abs(top(2) - target) < 1f)
    }

    @Test
    fun pinAndUnpinMoveSingleAndMultipleCardsWithSystemAnimationsOff() {
        val repo = FakeBoardRepository()
        fun publish(pins: Set<Long>) {
            repo.allBoardsFlow.value = (1L..4L).map {
                BoardSummary(it, null, "Board $it", 5L - it, null, 0, it in pins)
            }
        }
        publish(emptySet())
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        fun top(id: Long) = rule.onNodeWithText("Board $id").fetchSemanticsNode().boundsInRoot.top
        val firstRow = top(1)
        val secondRow = top(3)
        rule.mainClock.autoAdvance = false
        for (ids in listOf(setOf(3L), setOf(3L, 4L))) {
            rule.runOnIdle { publish(ids) }
            rule.mainClock.advanceTimeBy(160)
            for (id in ids) assertTrue(top(id) > firstRow && top(id) < secondRow)
            rule.mainClock.advanceTimeBy(320)
            for (id in ids) assertTrue(kotlin.math.abs(top(id) - firstRow) < 1f)
            assertTrue(top(1) > firstRow)
            rule.runOnIdle { publish(emptySet()) }
            rule.mainClock.advanceTimeBy(160)
            for (id in ids) assertTrue(top(id) > firstRow && top(id) < secondRow)
            rule.mainClock.advanceTimeBy(320)
            for (id in ids) assertTrue(kotlin.math.abs(top(id) - secondRow) < 1f)
            assertTrue(kotlin.math.abs(top(1) - firstRow) < 1f)
        }
    }

    @Test
    fun reversingLongListKeepsDepartingCardsOnlyDuringTheTransition() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = (1L..80L).map { BoardSummary(it, null, "Board $it", it, null, 0) }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        val old = rule.onNodeWithText("Board 80", useUnmergedTree = true)
        val initial = old.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { vm.selectSortOrder(BoardSortOrder.UPDATED_AT_ASC) }
        rule.mainClock.advanceTimeBy(160)
        val outgoing = old.fetchSemanticsNode().boundsInRoot
        assertTrue("outgoing: $initial → $outgoing", outgoing.top > initial.top)
        rule.mainClock.advanceTimeBy(320)
        old.assertDoesNotExist()
        rule.onNodeWithText("Board 1").assertIsDisplayed()
    }

    @Test
    fun sortAndColumnChangesMoveTheSameBoardThroughIntermediatePositions() {
        val repo = FakeBoardRepository().apply {
            allBoardsFlow.value = listOf("B", "A", "C", "D").mapIndexed { index, title ->
                BoardSummary(index + 1L, null, title, 4L - index, null, 0)
            }
        }
        val vm = HomeViewModel(repo, FakeAppSettingsStore(), FakeBoardTransfer())
        rule.setContent {
            InfCanvasTheme { Box(Modifier.width(420.dp)) { HomeScreen(vm) {} } }
        }
        rule.waitForIdle()
        fun bounds(title: String) = rule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
        val start = bounds("B")
        val right = bounds("A")
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { vm.selectSortOrder(BoardSortOrder.TITLE_ASC) }
        rule.mainClock.advanceTimeBy(160)
        val middle = bounds("B")
        assertTrue("sort: $start → $middle → $right", middle.left > start.left && middle.left < right.left)
        rule.mainClock.advanceTimeBy(320)
        val sorted = bounds("B")
        assertTrue(kotlin.math.abs(sorted.left - right.left) < 1f)

        val before = bounds("C")
        rule.runOnIdle { vm.selectBoardGrid(BoardGridSize.FOUR) }
        rule.mainClock.advanceTimeBy(160)
        val resizing = bounds("C")
        rule.mainClock.advanceTimeBy(320)
        val end = bounds("C")
        assertTrue("size: $before → $resizing → $end", resizing.width < before.width && resizing.width > end.width)
        assertTrue(resizing.top < before.top && resizing.top > end.top)
        assertTrue(resizing.left > before.left && resizing.left < end.left)

        rule.runOnIdle { vm.selectBoardGrid(BoardGridSize.TWO) }
        rule.mainClock.advanceTimeBy(160)
        val growing = bounds("C")
        assertTrue(growing.width > end.width && growing.width < before.width)
        rule.runOnIdle { vm.selectBoardGrid(BoardGridSize.THREE) }
        rule.mainClock.advanceTimeBy(480)
        val third = bounds("C")
        assertTrue(third.width > end.width && third.width < before.width)
        assertTrue(third.left > end.left && kotlin.math.abs(third.top - start.top) < 1f)
    }
}
