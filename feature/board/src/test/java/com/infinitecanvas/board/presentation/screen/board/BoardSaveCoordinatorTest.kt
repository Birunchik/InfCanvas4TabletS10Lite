package com.infinitecanvas.board.presentation.screen.board

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardSaveCoordinatorTest {
    @Test
    fun continuousGestureKeepsOneTimerAndSavesAfterLastMovement() = runTest {
        val writes = mutableListOf<Boolean>()
        val saves = BoardSaveCoordinator(
            this, this, StandardTestDispatcher(testScheduler), { testScheduler.currentTime }
        ) { _, preview ->
            writes.add(preview)
            preview
        }
        saves.attach(1)
        saves.scheduleAutoSave(regenerateThumbnail = true)
        val timer = coroutineContext.job.children.single()
        repeat(720) {
            advanceTimeBy(16)
            saves.scheduleAutoSave(regenerateThumbnail = false)
            assertSame(timer, coroutineContext.job.children.single())
        }
        advanceTimeBy(1499)
        runCurrent()
        assertEquals(emptyList<Boolean>(), writes)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(true), writes)
    }
}
