package com.infinitecanvas.board.presentation.screen.home

import org.junit.Assert.assertEquals
import org.junit.Test

class DragSelectionTest {
    private val ids = listOf(9L, 3L, 7L, 1L, 5L)
    private val toggled = mutableListOf<Long>()
    private val drag = DragSelection()

    @Test
    fun reversingRestoresOriginalSelectionEvenWhenCrossingStart() {
        val selected = mutableSetOf(3L, 1L)
        drag.start(2) {
            if (!selected.add(ids[it])) selected.remove(ids[it])
        }
        drag.moveTo(4)
        assertEquals(setOf(3L, 7L, 5L), selected)
        drag.moveTo(3)
        assertEquals(setOf(3L, 7L), selected)
        drag.moveTo(0)
        assertEquals(setOf(9L, 7L, 1L), selected)
        drag.moveTo(2)
        assertEquals(setOf(3L, 7L, 1L), selected)
    }

    @Test
    fun reversingThenExtendingAgainTogglesOnlyChangedIndices() {
        drag.start(2) { toggled.add(ids[it]) }
        drag.moveTo(4)
        drag.moveTo(3)
        drag.moveTo(3)
        drag.moveTo(4)

        assertEquals(listOf(7L, 1L, 5L, 5L, 5L), toggled)
    }

    @Test
    fun releaseStopsChangesToSelection() {
        drag.start(3) { toggled.add(ids[it]) }
        drag.moveTo(1)
        drag.finish()
        drag.moveTo(0)

        assertEquals(listOf(1L, 7L, 3L), toggled)
    }
}
