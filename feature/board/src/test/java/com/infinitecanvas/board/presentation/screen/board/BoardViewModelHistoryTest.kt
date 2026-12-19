package com.infinitecanvas.board.presentation.screen.board

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.infinitecanvas.board.domain.model.BoardDocument
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.testing.FakeBoardRepository
import com.infinitecanvas.board.testing.FakeBoardThumbnailer
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.board.testing.FakeIdGenerator
import com.infinitecanvas.board.testing.FakeImageStore
import com.infinitecanvas.board.testing.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelHistoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var repository: FakeBoardRepository
    private lateinit var thumbnailer: FakeBoardThumbnailer
    private lateinit var imageStore: FakeImageStore
    private lateinit var idGenerator: FakeIdGenerator
    private lateinit var store: ViewModelStore
    private lateinit var vm: BoardViewModel
    private lateinit var appScope: CoroutineScope

    @Test
    fun additiveLassoMergesWithoutAnExtraUndoForEmptyHits() = runTest(mainDispatcherRule.testDispatcher) {
        repository.boardToLoad = document(strokes = listOf(sampleStroke(1L), sampleStroke(2L)))
        vm.openBoard(1L)
        advanceUntilIdle()
        vm.commitLassoSelection(setOf(1L))
        vm.setAddToSelection(true)
        vm.commitLassoSelection(setOf(2L))
        vm.commitLassoSelection(emptySet())
        assertEquals(setOf(1L, 2L), vm.selectedStrokeIds.value)
        vm.undo()
        assertEquals(setOf(1L), vm.selectedStrokeIds.value)
        vm.redo()
        vm.setAddToSelection(false)
        vm.commitLassoSelection(setOf(2L))
        assertEquals(setOf(2L), vm.selectedStrokeIds.value)
    }

    @Before
    fun setUp() {
        repository = FakeBoardRepository()
        thumbnailer = FakeBoardThumbnailer()
        imageStore = FakeImageStore()
        idGenerator = FakeIdGenerator()
        store = ViewModelStore()
        appScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.testDispatcher)
        val factory = BoardViewModelFactory(
            repository, thumbnailer, imageStore, idGenerator, appScope, FakeAppSettingsStore(),
            nowMs = { mainDispatcherRule.testDispatcher.scheduler.currentTime }
        )
        vm = ViewModelProvider.create(store, factory)[BoardViewModel::class.java]
    }

    @Test
    fun `undo redo preserve contour and accept a new shape for the same strokes`() = runTest(mainDispatcherRule.testDispatcher) {
        repository.boardToLoad = document(strokes = listOf(sampleStroke(1L)))
        vm.openBoard(1L)
        advanceUntilIdle()
        val first = listOf(StrokePoint(0.0, 0.0, 1f), StrokePoint(100.0, 0.0, 1f), StrokePoint(0.0, 100.0, 1f))
        val second = first.map { it.copy(x = it.x - 20) }
        vm.commitLassoSelection(setOf(1L), first)
        vm.commitLassoSelection(setOf(1L), second)
        assertEquals(second, vm.selectionContour.value)
        vm.undo()
        assertEquals(first, vm.selectionContour.value)
        vm.undo()
        assertTrue(vm.selectionContour.value.isEmpty())
        vm.redo()
        assertEquals(first, vm.selectionContour.value)
        vm.moveSelectedStrokes(50.0, 75.0)
        assertEquals(first.map { it.copy(x = it.x + 50, y = it.y + 75) }, vm.selectionContour.value)
        vm.undo()
        assertEquals(first, vm.selectionContour.value)
    }

    @Test
    fun `undo and redo restore stroke commit`() = runTest(mainDispatcherRule.testDispatcher) {
        repository.boardToLoad = document(strokes = emptyList())
        vm.openBoard(1L)
        advanceUntilIdle()

        vm.onStrokeCommitted(sampleStroke(1L))
        advanceUntilIdle()
        assertEquals(1, vm.strokes.value.size)

        vm.undo()
        advanceUntilIdle()
        assertEquals(0, vm.strokes.value.size)
        assertTrue(vm.canRedo.value)

        vm.redo()
        advanceUntilIdle()
        assertEquals(1, vm.strokes.value.size)
        assertTrue(vm.canUndo.value)
    }

    @Test
    fun `scribble and its multiple targets undo and redo together`() = runTest(mainDispatcherRule.testDispatcher) {
        val lines = listOf(35.0, 65.0).mapIndexed { index, y ->
            Stroke.create(index + 1L, listOf(StrokePoint(0.0, y, 1f), StrokePoint(100.0, y, 1f)), Brush())
        }
        repository.boardToLoad = document(strokes = lines)
        vm.openBoard(1L)
        advanceUntilIdle()
        val wave = (0..400).map {
            StrokePoint(10 + it * 0.15, 50 - 50 * kotlin.math.cos(it * Math.PI / 100), 1f)
        }
        vm.onStrokeCommitted(Stroke.create(3L, wave, Brush()))
        assertTrue(vm.strokes.value.isEmpty())
        vm.undo()
        assertEquals(lines, vm.strokes.value)
        vm.redo()
        assertTrue(vm.strokes.value.isEmpty())
    }

    @Test
    fun `eraser session is a single undo step`() = runTest(mainDispatcherRule.testDispatcher) {
        repository.boardToLoad = document(strokes = emptyList())
        vm.openBoard(1L)
        advanceUntilIdle()

        vm.onStrokeCommitted(sampleStroke(1L))
        vm.onStrokeCommitted(sampleStroke(2L))
        advanceUntilIdle()
        assertEquals(2, vm.strokes.value.size)

        // Непрерывный жест ластика: два вызова erase, но один шаг истории.
        vm.beginEraseSession()
        vm.eraseStrokesByIds(setOf(1L))
        vm.eraseStrokesByIds(setOf(2L))
        vm.endEraseSession()
        assertEquals(0, vm.strokes.value.size)

        vm.undo()
        advanceUntilIdle()
        assertEquals("один undo должен вернуть оба стёртых штриха", 2, vm.strokes.value.size)
    }

    @Test
    fun `lasso selection is undoable`() = runTest(mainDispatcherRule.testDispatcher) {
        repository.boardToLoad = document(strokes = listOf(sampleStroke(1L)))
        vm.openBoard(1L)
        advanceUntilIdle()

        vm.commitLassoSelection(setOf(1L))
        assertEquals(setOf(1L), vm.selectedStrokeIds.value)

        vm.undo()
        advanceUntilIdle()
        assertEquals("undo должен вернуть пустое выделение", emptySet<Long>(), vm.selectedStrokeIds.value)

        vm.redo()
        advanceUntilIdle()
        assertEquals(setOf(1L), vm.selectedStrokeIds.value)
    }

    @Test
    fun `deleted image is restored by undo and removed again by redo`() = runTest(mainDispatcherRule.testDispatcher) {
        val image = BoardImage(
            id = 10L,
            fileName = "img.webp",
            bounds = WorldBounds(0.0, 0.0, 100.0, 100.0)
        )
        repository.boardToLoad = document(strokes = emptyList(), images = listOf(image))
        vm.openBoard(1L)
        advanceUntilIdle()
        assertEquals(1, vm.images.value.size)

        vm.selectImage(10L)
        vm.deleteSelectedImage()
        assertEquals(0, vm.images.value.size)

        vm.undo()
        advanceUntilIdle()
        assertEquals("undo должен вернуть удалённую картинку", 1, vm.images.value.size)

        vm.redo()
        advanceUntilIdle()
        assertEquals(0, vm.images.value.size)
        assertFalse(vm.canRedo.value)
    }

    // ── helpers ──
    private fun document(strokes: List<Stroke>, images: List<BoardImage> = emptyList()) = BoardDocument(
        summary = BoardSummary(
            id = 1L,
            folderId = null,
            title = "Test board",
            updatedAt = 0L,
            thumbnailPath = null,
            strokesCount = strokes.size
        ),
        strokes = strokes,
        images = images,
        viewport = ViewportState()
    )

    private fun sampleStroke(id: Long) = Stroke.create(
        id = id,
        points = listOf(
            StrokePoint(0.0, 0.0, 1f),
            StrokePoint(10.0, 10.0, 1f)
        ),
        brush = Brush()
    )
}
