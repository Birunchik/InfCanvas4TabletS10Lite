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

    // Одиночное вертикальное пересечение в x=50.
    private val singleCross = stroke(
        id = 2L,
        points = listOf(StrokePoint(50.0, 0.0, 1f), StrokePoint(50.0, 100.0, 1f))
    )

    // Зигзаг с двумя пересечениями (вниз на x=30, вверх на x=70).
    private val twoCrossZigzag = stroke(
        id = 3L,
        points = listOf(
            StrokePoint(30.0, 0.0, 1f),
            StrokePoint(30.0, 100.0, 1f),
            StrokePoint(70.0, 100.0, 1f),
            StrokePoint(70.0, 0.0, 1f)
        )
    )

    // Зигзаг с четырьмя пересечениями и чередованием направления (вниз/вверх/вниз/вверх).
    private val fourCrossZigzag = stroke(
        id = 4L,
        points = listOf(
            StrokePoint(10.0, 0.0, 1f),
            StrokePoint(10.0, 100.0, 1f),
            StrokePoint(30.0, 100.0, 1f),
            StrokePoint(30.0, 0.0, 1f),
            StrokePoint(50.0, 0.0, 1f),
            StrokePoint(50.0, 100.0, 1f),
            StrokePoint(70.0, 100.0, 1f),
            StrokePoint(70.0, 0.0, 1f)
        )
    )

    // Почти параллельное (≈10°) пересечение — должно отсеиваться фильтром по углу.
    private val shallowCross = stroke(
        id = 5L,
        points = listOf(StrokePoint(0.0, 40.0, 1f), StrokePoint(100.0, 58.0, 1f))
    )

    @Test
    fun `single crossing is not a scribble`() {
        assertThat(StrokeCrossing.findCrossedIds(singleCross, listOf(target))).isEmpty()
    }

    @Test
    fun `two crossings are not a scribble`() {
        // Порог поднят до 4: перекладина буквы (2 пересечения) больше не стирает.
        assertThat(StrokeCrossing.findCrossedIds(twoCrossZigzag, listOf(target))).isEmpty()
    }

    @Test
    fun `four alternating crossings is a scribble`() {
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(target))).containsExactly(1L)
    }

    @Test
    fun `zigzag crossing signs alternate`() {
        val signs = StrokeCrossing.steepCrossingSigns(fourCrossZigzag.points, target.points)
        assertThat(signs).hasSize(4)
        assertThat(StrokeCrossing.hasSignFlip(signs)).isTrue()
    }

    @Test
    fun `shallow crossing is filtered by angle`() {
        assertThat(StrokeCrossing.steepCrossingSigns(shallowCross.points, target.points)).isEmpty()
    }

    @Test
    fun `endpoint touch is not a crossing`() {
        val touch = stroke(
            id = 6L,
            points = listOf(StrokePoint(50.0, 50.0, 1f), StrokePoint(50.0, 0.0, 1f))
        )
        assertThat(StrokeCrossing.steepCrossingSigns(touch.points, target.points)).isEmpty()
    }

    @Test
    fun `new stroke is excluded from result`() {
        // В кандидатах лежит и сам новый штрих (тот же id) — он не должен попасть в результат.
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(target, fourCrossZigzag)))
            .containsExactly(1L)
    }
}
