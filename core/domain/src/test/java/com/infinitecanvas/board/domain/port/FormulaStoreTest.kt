package com.infinitecanvas.board.domain.port

import com.google.common.truth.Truth.assertThat
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import org.junit.Test

class FormulaStoreTest {
    @Test fun neverReturnsPartialSelection() {
        val ink = listOf(4L, 3L, 2L).map {
            Stroke.create(it, listOf(StrokePoint(0.0, 0.0, 1f)), Brush())
        }
        assertThat(formulaStrokes(ink, setOf(3L, 9L))).isEmpty()
        assertThat(formulaStrokes(ink, setOf(2L, 4L))).containsExactly(ink[0], ink[2]).inOrder()
    }
}
