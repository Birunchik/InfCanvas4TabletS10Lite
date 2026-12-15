package com.infinitecanvas.board.presentation.canvas

import com.infinitecanvas.board.domain.model.StrokePoint
import kotlin.math.abs

/** Same implicitly closed polygon as the lasso, including its boundary. */
internal fun selectionContains(points: List<StrokePoint>, x: Double, y: Double): Boolean {
    if (points.size < 3) return false
    var inside = false
    var j = points.lastIndex
    for (i in points.indices) {
        val a = points[j]
        val b = points[i]
        val cross = (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x)
        if (abs(cross) < 1e-8 && x >= minOf(a.x, b.x) && x <= maxOf(a.x, b.x) &&
            y >= minOf(a.y, b.y) && y <= maxOf(a.y, b.y)) return true
        if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) {
            inside = !inside
        }
        j = i
    }
    return inside
}
