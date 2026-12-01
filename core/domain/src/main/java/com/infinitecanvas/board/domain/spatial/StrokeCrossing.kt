package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint

/**
 * Чистая геометрия «перечёркивания»: считает, сколько раз новый штрих пересекает
 * сегменты существующего штриха. Нужно для scribble-erase — ручка удаляет штрих,
 * только если перечеркнула его несколько раз (не одно случайное касание).
 */
object StrokeCrossing {

    /**
     * Возвращает id кандидатов, которые [newStroke] перечёркивает хотя бы
     * [minCrossings] раз. Сам [newStroke] из результата исключается.
     */
    fun findCrossedIds(
        newStroke: Stroke,
        candidates: List<Stroke>,
        minCrossings: Int = 2
    ): Set<Long> {
        if (minCrossings < 1) return emptySet()
        val newPoints = newStroke.points
        if (newPoints.size < 2) return emptySet()

        val result = HashSet<Long>()
        for (candidate in candidates) {
            if (candidate.id == newStroke.id) continue
            if (countCrossings(newPoints, candidate.points) >= minCrossings) {
                result.add(candidate.id)
            }
        }
        return result
    }

    /** Число собственных (не касающихся концами) пересечений сегментов двух линий. */
    fun countCrossings(newPoints: List<StrokePoint>, targetPoints: List<StrokePoint>): Int {
        if (newPoints.size < 2 || targetPoints.size < 2) return 0
        var count = 0
        for (i in 1 until newPoints.size) {
            val p1 = newPoints[i - 1]
            val p2 = newPoints[i]
            for (j in 1 until targetPoints.size) {
                val p3 = targetPoints[j - 1]
                val p4 = targetPoints[j]
                if (segmentsProperlyIntersect(p1, p2, p3, p4)) {
                    count++
                }
            }
        }
        return count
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
