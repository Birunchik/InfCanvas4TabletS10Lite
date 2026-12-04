package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Алгоритм «перечёркивания» (scribble-erase).
 *
 * Ручка стирает штрих, если новый штрих перечёркивает его как зигзаг, а не случайно задевает:
 *  - пересечений не меньше [MIN_CROSSINGS];
 *  - пересечения «крутые» (угол между сегментами ≥ [MIN_ANGLE_DEG]) — почти параллельные касания отбрасываются;
 *  - знак пересечения чередуется (движение «вниз-вверх»), а не идёт в одну сторону;
 *  - пересечения разбросаны вдоль цели ([MIN_COVERAGE] её длины), а не собраны в одной точке;
 *  - сегменты перечёркивания идут в одну сторону (круговая согласованность ≥ [MIN_DIRECTION_CONSISTENCY]), а не веером.
 *
 * Сам новый штрих в результат не входит — его удаляет контроллер вместе с перечёркнутыми.
 */
object StrokeCrossing {

    /** Минимальное число «крутых» пересечений. */
    const val MIN_CROSSINGS = 4

    /** Угол между сегментами (в градусах), ниже которого пересечение не считается перечёркиванием. */
    const val MIN_ANGLE_DEG = 25.0

    /** Минимальная доля длины цели, которую должны покрыть пересечения. */
    const val MIN_COVERAGE = 0.3

    /** Порог круговой согласованности направлений (длина результирующего вектора, 0..1). */
    const val MIN_DIRECTION_CONSISTENCY = 0.85

    /** Минимальное число резких поворотов (> ~60°), чтобы штрих считался «зигзагом-перечёркиванием». */
    const val MIN_TURNS = 2

    /**
     * Возвращает id кандидатов, которые [newStroke] перечёркивает по всем признакам.
     * Сам [newStroke] исключается.
     */
    fun findCrossedIds(
        newStroke: Stroke,
        candidates: List<Stroke>,
        minCrossings: Int = MIN_CROSSINGS,
        minAngleDeg: Double = MIN_ANGLE_DEG,
        minCoverage: Double = MIN_COVERAGE,
        minDirectionConsistency: Double = MIN_DIRECTION_CONSISTENCY
    ): Set<Long> {
        if (minCrossings < 1) return emptySet()
        val newPoints = newStroke.points
        // Дешёвый предфильтр: обычные штрихи письма не проходят — дорогой поиск пересечений
        // (O(кандидаты × сегменты²)) не запускается на каждом коммите.
        if (!looksLikeScribble(newPoints, minCrossings)) return emptySet()
        val result = HashSet<Long>()
        for (candidate in candidates) {
            if (candidate.id == newStroke.id) continue
            val stats = steepCrossings(newPoints, candidate.points, minAngleDeg)
            if (stats.count >= minCrossings &&
                hasSignFlip(stats.signs) &&
                stats.coverage >= minCoverage &&
                stats.directionConsistency >= minDirectionConsistency
            ) {
                result.add(candidate.id)
            }
        }
        return result
    }

    /**
     * Дешёвый предфильтр «похоже на перечёркивание»: штрих должен содержать достаточно
     * сегментов (≥ [minCrossings]) и хотя бы [MIN_TURNS] резких поворотов (зигзаг).
     * Прямые линии и плавные кривые (письмо) отсекаются за O(N) без тригонометрии.
     */
    fun looksLikeScribble(points: List<StrokePoint>, minCrossings: Int = MIN_CROSSINGS): Boolean {
        val n = points.size
        if (n < minCrossings + 1) return false

        var turns = 0
        for (i in 2 until n) {
            val ax = points[i - 1].x - points[i - 2].x
            val ay = points[i - 1].y - points[i - 2].y
            val bx = points[i].x - points[i - 1].x
            val by = points[i].y - points[i - 1].y
            val len1 = hypot(ax, ay)
            val len2 = hypot(bx, by)
            if (len1 == 0.0 || len2 == 0.0) continue
            // Поворот больше ~60° (cos 60° = 0.5).
            if (ax * bx + ay * by < 0.5 * len1 * len2) turns++
        }
        return turns >= MIN_TURNS
    }

    /**
     * Знаки (+1/-1) собственных пересечений сегментов, прошедших фильтр по углу.
     * Знак — ориентация направления [newPoints] относительно направления цели.
     */
    internal fun steepCrossingSigns(
        newPoints: List<StrokePoint>,
        targetPoints: List<StrokePoint>,
        minAngleDeg: Double = MIN_ANGLE_DEG
    ): List<Int> = steepCrossings(newPoints, targetPoints, minAngleDeg).signs

    /** Есть ли среди пересечений смена направления (хотя бы одна пара соседних знаков с разными знаками). */
    internal fun hasSignFlip(signs: List<Int>): Boolean {
        for (i in 1 until signs.size) {
            if (signs[i] != signs[i - 1]) return true
        }
        return false
    }

    /** Сводка по пересечениям: знаки, покрытие вдоль цели, согласованность направления. */
    private class CrossingStats(
        val signs: List<Int>,
        private val minArcPos: Double,
        private val maxArcPos: Double,
        private val dirCos: Double,
        private val dirSin: Double,
        private val targetLength: Double
    ) {
        val count: Int get() = signs.size

        /** Доля длины цели, покрытая пересечениями: (max − min) / targetLength. */
        val coverage: Double
            get() = if (count > 0 && targetLength > 1e-9) {
                ((maxArcPos - minArcPos) / targetLength).coerceIn(0.0, 1.0)
            } else 0.0

        /** Длина результирующего вектора неориентированных направлений (0..1). */
        val directionConsistency: Double
            get() = if (count > 0) hypot(dirCos, dirSin) / count else 0.0
    }

    private fun steepCrossings(
        newPoints: List<StrokePoint>,
        targetPoints: List<StrokePoint>,
        minAngleDeg: Double
    ): CrossingStats {
        val n = newPoints.size
        val m = targetPoints.size
        if (n < 2 || m < 2) {
            return CrossingStats(emptyList(), 0.0, 0.0, 0.0, 0.0, 0.0)
        }

        // Кумулятивная длина дуги цели: arcPos пересечения = cumLen[j-1] + t * len(segment).
        val cumLen = DoubleArray(m)
        var totalLen = 0.0
        for (k in 1 until m) {
            totalLen += hypot(targetPoints[k].x - targetPoints[k - 1].x, targetPoints[k].y - targetPoints[k - 1].y)
            cumLen[k] = totalLen
        }

        val minCos = cos(minAngleDeg * PI / 180.0)
        val signs = ArrayList<Int>(8)
        var minArc = Double.POSITIVE_INFINITY
        var maxArc = Double.NEGATIVE_INFINITY
        var dirCos = 0.0
        var dirSin = 0.0

        for (i in 1 until n) {
            val a = newPoints[i - 1]
            val b = newPoints[i]
            val rx = b.x - a.x
            val ry = b.y - a.y
            val lenS = hypot(rx, ry)
            if (lenS == 0.0) continue

            // Неориентированное направление через удвоение угла: cos(2θ), sin(2θ).
            val cos2 = (rx * rx - ry * ry) / (lenS * lenS)
            val sin2 = 2.0 * rx * ry / (lenS * lenS)

            for (j in 1 until m) {
                val c = targetPoints[j - 1]
                val d = targetPoints[j]
                val tx = d.x - c.x
                val ty = d.y - c.y
                val lenT = hypot(tx, ty)
                if (lenT == 0.0) continue

                // Фильтр по углу: почти параллельные сегменты — не перечёркивание.
                val cosAbs = abs(rx * tx + ry * ty) / (lenS * lenT)
                if (cosAbs > minCos) continue

                if (segmentsProperlyIntersect(a, b, c, d)) {
                    val denom = rx * ty - ry * tx // cross(direction(S), direction(T)), ≠ 0
                    if (denom == 0.0) continue

                    signs.add(if (denom >= 0) 1 else -1)

                    // Параметр пересечения вдоль сегмента цели → позиция по дуге.
                    val qx = c.x - a.x
                    val qy = c.y - a.y
                    val crossQR = qx * ry - qy * rx
                    val t = crossQR / denom
                    val arc = cumLen[j - 1] + t * lenT
                    if (arc < minArc) minArc = arc
                    if (arc > maxArc) maxArc = arc

                    dirCos += cos2
                    dirSin += sin2
                }
            }
        }
        return CrossingStats(signs, minArc, maxArc, dirCos, dirSin, totalLen)
    }

    // Ориентация тройки точек: >0 против часовой, <0 по часовой, ==0 коллинеарны.
    private fun orientation(
        ax: Double, ay: Double,
        bx: Double, by: Double,
        cx: Double, cy: Double
    ): Double = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    // Собственное пересечение: концы не считаются (случайное касание концом не должно
    // «перечёркивать»). Коллинеарное наложение игнорируем — это не крест.
    private fun segmentsProperlyIntersect(
        a: StrokePoint, b: StrokePoint,
        c: StrokePoint, d: StrokePoint
    ): Boolean {
        val d1 = orientation(c.x, c.y, d.x, d.y, a.x, a.y)
        val d2 = orientation(c.x, c.y, d.x, d.y, b.x, b.y)
        val d3 = orientation(a.x, a.y, b.x, b.y, c.x, c.y)
        val d4 = orientation(a.x, a.y, b.x, b.y, d.x, d.y)

        val cross1 = (d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)
        val cross2 = (d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0)
        return cross1 && cross2
    }
}
