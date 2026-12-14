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

    @Test
    fun `all enclosed marks are erased independently of neighboring strokes`() {
        val zigzag = stroke(10, fourCrossZigzag.points.map { it.copy(x = it.y, y = it.x) })
        fun stem(id: Long, x: Double, top: Double) =
            stroke(id, listOf(StrokePoint(x, top, 1f), StrokePoint(x, 80.0, 1f)))
        val left = stem(1, 20.0, 0.0)
        val right = stem(2, 70.0, 0.0)
        val short = stem(3, 45.0, 40.0)
        val dot = stroke(4, listOf(StrokePoint(45.0, 28.0, 1f)))
        val punctuation = stroke(5, listOf(StrokePoint(57.0, 28.0, 1f)))
        val outside = stem(6, 110.0, 40.0)
        val untouched = stem(7, 55.0, 72.0)
        val candidates = listOf(dot, short, punctuation, outside, untouched, right, left)
        assertThat(StrokeCrossing.findCrossedIds(zigzag, candidates)).containsExactly(1L, 2L, 3L, 4L, 5L)
        assertThat(StrokeCrossing.findCrossedIds(zigzag, candidates - right)).containsExactly(1L, 3L, 4L, 5L)
    }

    @Test
    fun `rounded reversals work at different angles and scales`() {
        for (angle in listOf(0.0, 0.63, 1.57)) for (scale in listOf(0.05, 100.0)) {
            val c = kotlin.math.cos(angle) * scale
            val s = kotlin.math.sin(angle) * scale
            fun point(x: Double, y: Double) = StrokePoint(500 + c*x - s*y, 300 + s*x + c*y, 1f)
            val wave = stroke(10, (0..400).map {
                point(10 + it * 0.15, 50 - 50 * kotlin.math.cos(it * Math.PI / 100))
            })
            val line = stroke(1, listOf(point(0.0, 47.0), point(100.0, 47.0)))
            val beyond = stroke(2, listOf(point(0.0, 110.0), point(100.0, 110.0)))
            assertThat(StrokeCrossing.findCrossedIds(wave, listOf(line, beyond))).containsExactly(1L)
        }
    }

    @Test
    fun `many intersections along a grazing edge do not erase a letter`() {
        val loops = stroke(8, (0..4).map { StrokePoint(if (it % 2 == 0) 1.0 else 12.0, 20.0 + it * 15, 1f) })
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(loops))).isEmpty()
    }

    @Test
    fun `three passes through a mostly covered stroke suffice but a long line survives`() {
        val short = stroke(8, listOf(StrokePoint(15.0, 45.0, 1f), StrokePoint(78.0, 45.0, 1f)))
        val long = stroke(9, listOf(StrokePoint(-200.0, 45.0, 1f), StrokePoint(300.0, 45.0, 1f)))
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(short, long))).containsExactly(8L)
    }

    @Test
    fun `backtracking over one spot has no area`() {
        val retrace = stroke(10, fourCrossZigzag.points.map { it.copy(x = 40.0) })
        assertThat(StrokeCrossing.findCrossedIds(retrace, listOf(target))).isEmpty()
    }

    @Test
    fun `sampling both paths at intersections does not change the result`() {
        val sampled = stroke(10, fourCrossZigzag.points.zipWithNext().flatMap { (a, b) ->
            if (a.x == b.x) listOf(a, a.copy(y = 50.0)) else listOf(a)
        } + fourCrossZigzag.points.last())
        val line = stroke(1, (0..10).map { StrokePoint(it * 10.0, 50.0, 1f) })
        assertThat(StrokeCrossing.findCrossedIds(sampled, listOf(line))).containsExactly(1L)
    }

    @Test
    fun `a wide gap between pairs of passes does not count as coverage`() {
        val gap = stroke(10, fourCrossZigzag.points.map {
            it.copy(x = when (it.x) {
                30.0 -> 12.0
                50.0 -> 68.0
                else -> it.x
            })
        })
        assertThat(StrokeCrossing.findCrossedIds(gap, listOf(target))).isEmpty()
    }

    @Test
    fun `mask erases uncut dots and parallel lines between passes`() {
        val dot = stroke(11, listOf(StrokePoint(20.0, 40.0, 1f)))
        val parallel = stroke(12, listOf(StrokePoint(40.0, 30.0, 1f), StrokePoint(40.0, 70.0, 1f)))
        val outside = stroke(13, listOf(StrokePoint(85.0, 40.0, 1f)))
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(dot, parallel, outside)))
            .containsExactly(11L, 12L)
    }

    @Test
    fun `center allows partial coverage but a grazing line survives`() {
        fun line(id: Long, x: Double) = stroke(id, listOf(
            StrokePoint(x, 50.0, 1f), StrokePoint(x + 200, 50.0, 1f)
        ))
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(line(11, -60.0), line(12, 0.0))))
            .containsExactly(11L)
    }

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
    fun `touching the outside edge does not erase a stroke`() {
        val touch = stroke(6L, listOf(StrokePoint(0.0, 50.0, 1f), StrokePoint(10.0, 50.0, 1f)))
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(touch))).isEmpty()
    }

    @Test
    fun `new stroke is excluded from result`() {
        // В кандидатах лежит и сам новый штрих (тот же id) — он не должен попасть в результат.
        assertThat(StrokeCrossing.findCrossedIds(fourCrossZigzag, listOf(target, fourCrossZigzag)))
            .containsExactly(1L)
    }
}
