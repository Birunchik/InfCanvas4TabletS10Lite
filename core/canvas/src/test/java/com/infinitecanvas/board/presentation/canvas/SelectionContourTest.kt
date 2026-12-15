package com.infinitecanvas.board.presentation.canvas

import com.infinitecanvas.board.domain.model.StrokePoint
import org.junit.Assert.*
import org.junit.Test

class SelectionContourTest {
    private val polygon = listOf(
        StrokePoint(0.0, 0.0, 1f), StrokePoint(100.0, 0.0, 1f),
        StrokePoint(100.0, 30.0, 1f), StrokePoint(30.0, 30.0, 1f),
        StrokePoint(30.0, 100.0, 1f), StrokePoint(0.0, 100.0, 1f)
    )

    @Test fun `drag uses concave contour instead of bounding rectangle`() {
        assertTrue(selectionContains(polygon, 10.0, 80.0))
        assertTrue(selectionContains(polygon, 80.0, 10.0))
        assertFalse(selectionContains(polygon, 80.0, 80.0))
        assertFalse(selectionContains(polygon, -10.0, 10.0))
        assertTrue(selectionContains(polygon, 0.0, 50.0))
    }

    @Test fun `translated contour retains its shape`() {
        val moved = polygon.map { it.copy(x = it.x + 200, y = it.y - 100) }
        assertTrue(selectionContains(moved, 210.0, -20.0))
        assertFalse(selectionContains(moved, 280.0, -20.0))
        assertFalse(selectionContains(emptyList(), 0.0, 0.0))
    }
}
