package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.Stroke
import kotlin.math.abs
import kotlin.math.hypot

/** Зигзаг распознаётся один раз. Внутри его маски пересечения с пером не обязательны. */
object StrokeCrossing {
    private const val MIN_PASSES = 4
    private const val MIN_COVERAGE = 0.4
    private const val CENTERED_COVERAGE = 0.2

    fun recognize(stroke: Stroke): ScribbleGesture? =
        ScribbleGesture.detect(stroke.points, MIN_PASSES)

    fun findCrossedIds(
        newStroke: Stroke,
        index: Quadtree,
        gesture: ScribbleGesture? = recognize(newStroke)
    ): Set<Long> {
        if (gesture == null) return emptySet()
        val candidates = ArrayList<Stroke>(16)
        val bounds = newStroke.bounds
        // Точка над i может быть выше верхнего прохода зигзага.
        val pad = gesture.padding
        index.query(bounds.copy(
            minX = bounds.minX - pad, maxX = bounds.maxX + pad,
            minY = bounds.minY - 2 * bounds.height - pad, maxY = bounds.maxY + pad
        ), candidates)
        return select(newStroke, candidates, gesture)
    }

    internal fun findCrossedIds(newStroke: Stroke, candidates: List<Stroke>): Set<Long> {
        val gesture = recognize(newStroke) ?: return emptySet()
        return select(newStroke, candidates, gesture)
    }

    private fun select(newStroke: Stroke, candidates: List<Stroke>, gesture: ScribbleGesture): Set<Long> {
        val result = HashSet<Long>()
        for (stroke in candidates) {
            if (stroke.id == newStroke.id) continue
            val covered = gesture.coverage(stroke.points)
            if (covered <= CENTERED_COVERAGE) continue
            if (covered <= MIN_COVERAGE && !gesture.contains(stroke.bounds.centerX, stroke.bounds.centerY)) continue
            result.add(stroke.id)
            if (stroke.brush.type == newStroke.brush.type) {
                findDot(stroke, candidates, newStroke.id)?.let { result.add(it.id) }
            }
        }
        return result
    }

    private fun findDot(stem: Stroke, candidates: List<Stroke>, gestureId: Long): Stroke? {
        val top = stem.points.minBy { it.y }
        val height = stem.points.maxOf { it.y } - top.y
        // Сравниваем координаты самих точек без отступов кисти в bounds.
        if (height <= 2 * (stem.points.maxOf { it.x } - stem.points.minOf { it.x })) return null
        val radius = height * 0.3
        return candidates.asSequence()
            .filter { it.id != gestureId && it.brush == stem.brush && it.points.isNotEmpty() }
            .filter { dot ->
                val first = dot.points.first()
                dot.points.all {
                    abs(it.x - stem.bounds.centerX) <= height * 0.4 && it.y < top.y && top.y - it.y <= height &&
                        hypot(it.x - first.x, it.y - first.y) <= radius
                }
            }
            .minByOrNull { hypot(it.bounds.centerX - top.x, it.bounds.centerY - top.y) }
    }
}
