package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StrokeCrossingTest {

    private fun stroke(id: Long, points: List<StrokePoint>): Stroke =
        Stroke.create(id = id, points = points, brush = Brush())

    // Горизонтальный целевой штрих на y=50.
    private val target = stroke(
        id = 1L,
        points = listOf(StrokePoint(0.0, 50.0, 1f), StrokePoint(100.0, 50.0, 1f))
    )

    @Test
    fun `single crossing is not a scribble`() {
        // Вертикальный штрих пересекает цель один раз (x=50, y 0..100).
        val cross = stroke(
            id = 2L,
            points = listOf(StrokePoint(50.0, 0.0, 1f), StrokePoint(50.0, 100.0, 1f))
        )

        assertThat(StrokeCrossing.countCrossings(cross.points, target.points)).isEqualTo(1)
        assertThat(StrokeCrossing.findCrossedIds(cross, listOf(target), minCrossings = 2)).isEmpty()
    }

    @Test
    fun `zigzag with two crossings is a scribble`() {
        // Зигзаг: вниз через y=50 в x=30, вверх через y=50 в x=70 — два пересечения.
        val zigzag = stroke(
            id = 2L,
            points = listOf(
                StrokePoint(30.0, 0.0, 1f),
                StrokePoint(30.0, 100.0, 1f),
                StrokePoint(70.0, 100.0, 1f),
                StrokePoint(70.0, 0.0, 1f)
            )
        )

        assertThat(StrokeCrossing.countCrossings(zigzag.points, target.points)).isEqualTo(2)
        assertThat(StrokeCrossing.findCrossedIds(zigzag, listOf(target), minCrossings = 2))
            .containsExactly(1L)
    }

    @Test
    fun `new stroke is excluded from result`() {
        val zigzag = stroke(
            id = 2L,
            points = listOf(
                StrokePoint(30.0, 0.0, 1f),
                StrokePoint(30.0, 100.0, 1f),
                StrokePoint(70.0, 100.0, 1f),
                StrokePoint(70.0, 0.0, 1f)
            )
        )
        // В кандидатах лежит и сам новый штрих (тот же id) — он не должен попасть в результат.
        assertThat(StrokeCrossing.findCrossedIds(zigzag, listOf(target, zigzag), minCrossings = 2))
            .containsExactly(1L)
    }

    @Test
    fun `endpoint touch is not a crossing`() {
        // Новый штрих касается цели концом (в точке (50,50)) — не собственное пересечение.
        val touch = stroke(
            id = 2L,
            points = listOf(StrokePoint(50.0, 50.0, 1f), StrokePoint(50.0, 0.0, 1f))
        )

        assertThat(StrokeCrossing.countCrossings(touch.points, target.points)).isEqualTo(0)
    }
}
