package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.StrokePoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/** Маска между соседними проходами в локальных координатах жеста. */
class ScribbleGesture private constructor(
    private val origin: StrokePoint,
    private val ux: Double,
    private val uy: Double
) {
    private fun along(x: Double, y: Double) = (x - origin.x) * ux + (y - origin.y) * uy
    private fun across(p: StrokePoint) = (p.y - origin.y) * ux - (p.x - origin.x) * uy

    companion object {
        private const val SIZE = 32
        private const val MIN_ALIGNMENT = 0.4
        // При движении вдоль слова соседние проходы перекрывают только его часть.
        private const val MIN_SWEEP = 0.22
        private const val MIN_TOTAL_SWEEP = 2.4
        private const val MIN_WIDTH_RATIO = 0.01
        private const val MIN_RELATIVE_SWEEP = 0.36
        private const val MAX_GAP = 0.6

        internal fun detect(points: List<StrokePoint>, minimum: Int): ScribbleGesture? {
            if (minimum < 1 || points.size <= minimum) return null
            // Среднее удвоенного угла с весом по длине: встречные движения
            // усиливают одну ось, частота событий стилуса не задаёт её направление.
            var xx = 0.0
            var xy = 0.0
            var length = 0.0
            for (i in 1 until points.size) {
                val dx = points[i].x - points[i - 1].x
                val dy = points[i].y - points[i - 1].y
                val len = hypot(dx, dy)
                if (len == 0.0) continue
                xx += (dx * dx - dy * dy) / len
                xy += 2 * dx * dy / len
                length += len
            }
            if (length == 0.0 || hypot(xx, xy) < MIN_ALIGNMENT * length) return null
            val angle = atan2(xy, xx) / 2
            val gesture = ScribbleGesture(points.first(), cos(angle), sin(angle))
            return gesture.takeIf { it.trace(points, minimum) }
        }
    }

    private var start = 0.0
    private var bottom = 0.0
    private var span = 0.0
    private var width = 0.0
    internal var padding = 0.0
        private set
    private lateinit var mask: BooleanArray

    private fun trace(points: List<StrokePoint>, minimum: Int): Boolean {
        var end = 0.0
        var top = 0.0
        for (p in points) {
            val x = along(p.x, p.y)
            val y = across(p)
            start = min(start, x)
            end = max(end, x)
            bottom = min(bottom, y)
            top = max(top, y)
        }
        span = end - start
        width = top - bottom
        // У рукописной m короткие вертикали постепенно уходят в сторону.
        if (span <= 0 || width < span * MIN_WIDTH_RATIO || width > span) return false

        // Направление меняется после достаточно большого обратного хода.
        // Мелкая дрожь и скругления в точке разворота не добавляют проходов.
        val threshold = span * MIN_SWEEP
        val turns = arrayListOf(0)
        var extreme = 0
        var direction = 0
        fun x(i: Int) = along(points[i].x, points[i].y)
        for (i in 1 until points.size) {
            val delta = x(i) - x(extreme)
            if (direction == 0) {
                if (abs(delta) < threshold) continue
                direction = if (delta > 0) 1 else -1
                extreme = i
            } else if (direction * delta > 0) {
                extreme = i
            } else if (direction * delta <= -threshold) {
                turns.add(extreme)
                direction = -direction
                extreme = i
            }
        }
        if (direction == 0 || turns.size < minimum) return false
        turns.add(extreme)
        var travel = 0.0
        var shortest = span
        var longest = 0.0
        for (k in 1 until turns.size) {
            val distance = abs(x(turns[k]) - x(turns[k - 1]))
            travel += distance
            // Первый и последний проходы могут быть неполными. У связного
            // письма внутри слова часто чередуются короткие и высокие петли.
            if (k > 1 && k < turns.lastIndex) {
                shortest = min(shortest, distance)
                longest = max(longest, distance)
            }
        }
        if (travel < span * MIN_TOTAL_SWEEP || shortest < longest * MIN_RELATIVE_SWEEP) return false
        // У узкой полосы рукописные петли выступают за край. Ограничиваем
        // запас исходной шириной, чтобы не захватить соседнюю строку.
        padding = ((span - 2 * width) * 0.18).coerceIn(0.0, width * 0.4)
        val maxGap = MAX_GAP * width
        bottom -= padding
        width += 2 * padding
        val margin = max(SIZE / 8, ceil(SIZE * padding / width).toInt())
        mask = BooleanArray(SIZE * SIZE)
        val previous = IntArray(SIZE) { -1 }
        val current = IntArray(SIZE)
        for (k in 1 until turns.size) {
            current.fill(-1)
            val directionSign = sign(x(turns[k]) - x(turns[k - 1])).toInt()
            for (i in turns[k - 1] + 1..turns[k]) {
                val a = (x(i - 1) - start) * SIZE / span
                val b = (x(i) - start) * SIZE / span
                if ((b - a) * directionSign <= 0) continue
                // По одному отсчёту на столбец для каждого прохода.
                for (col in max(0, min(a, b).toInt())..min(SIZE - 1, max(a, b).toInt())) {
                    val t = (col + 0.5 - a) / (b - a)
                    if (t !in 0.0..1.0) continue
                    val y = across(points[i - 1]) * (1 - t) + across(points[i]) * t
                    current[col] = row(y)
                }
            }
            // Заполняем полосы между соседними проходами, пропуская большие разрывы.
            for (col in current.indices) {
                val a = previous[col]
                val b = current[col]
                if (a >= 0 && b >= 0 && abs(a - b) * width <= SIZE * maxGap) {
                    val first = max(0, min(a, b) - margin)
                    val last = min(SIZE - 1, max(a, b) + margin)
                    for (r in first..last) mask[r * SIZE + col] = true
                }
                previous[col] = b
            }
        }
        return mask.any { it }
    }

    /** Четыре угла каждой сплошной полосы в мировых координатах для отладочной подсветки. */
    fun forEachStrip(emit: (Double, Double, Double, Double, Double, Double, Double, Double) -> Unit) {
        fun x(u: Double, v: Double) = origin.x + ux * u - uy * v
        fun y(u: Double, v: Double) = origin.y + uy * u + ux * v
        for (col in 0 until SIZE) {
            var r = 0
            while (r < SIZE) {
                if (!mask[r * SIZE + col]) {
                    r++
                    continue
                }
                val a = start + col * span / SIZE
                val b = start + (col + 1) * span / SIZE
                val low = bottom + r * width / SIZE
                while (r < SIZE && mask[r * SIZE + col]) r++
                val high = bottom + r * width / SIZE
                emit(x(a, low), y(a, low), x(b, low), y(b, low),
                    x(b, high), y(b, high), x(a, high), y(a, high))
            }
        }
    }

    internal fun contains(x: Double, y: Double) =
        inside(along(x, y) - start, (y - origin.y) * ux - (x - origin.x) * uy - bottom)

    private fun inside(u: Double, v: Double): Boolean {
        if (u <= 0 || u >= span || v <= 0 || v >= width) return false
        val col = (u * SIZE / span).toInt().coerceAtMost(SIZE - 1)
        return mask[row(v + bottom) * SIZE + col]
    }

    private fun row(y: Double) = ((y - bottom) * SIZE / width).toInt().coerceIn(0, SIZE - 1)

    /** Доля длины в полосах жеста. Длинные сегменты учитываются и при редких отсчётах. */
    internal fun coverage(points: List<StrokePoint>): Double {
        var covered = 0.0
        var total = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val length = hypot(b.x - a.x, b.y - a.y)
            total += length
            val x = along(a.x, a.y) - start
            val y = across(a) - bottom
            val dx = along(b.x, b.y) - start - x
            val dy = across(b) - bottom - y
            val steps = ceil(SIZE * max(abs(dx) / span, abs(dy) / width)).toInt().coerceIn(1, SIZE * 2)
            for (j in 0 until steps) {
                val t = (j + 0.5) / steps
                val u = x + t * dx
                val v = y + t * dy
                if (inside(u, v)) covered += length / steps
            }
        }
        if (total > 0) return covered / total
        val point = points.firstOrNull() ?: return 0.0
        return if (contains(point.x, point.y)) 1.0 else 0.0
    }
}
