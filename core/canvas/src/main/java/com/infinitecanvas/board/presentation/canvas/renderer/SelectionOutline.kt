package com.infinitecanvas.board.presentation.canvas.renderer

import android.graphics.Canvas
import android.graphics.Paint

/** Screen-space dashes. A stroked rectangle with a PathEffect can cause a new
 * GPU mask as large as the selection on every fractional drag offset. Batch
 * only the visible dashes and preserve phase when an edge leaves the screen. */
internal class SelectionOutline {
    private val lines = FloatArray(1024)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff276de8.toInt()
        strokeWidth = 2f
    }
    private var used = 0

    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, w: Float, h: Float) {
        used = 0
        val width = (right - left).coerceAtLeast(1f)
        val height = (bottom - top).coerceAtLeast(1f)
        edge(canvas, left, top, width, w, h, false, false, 0f)
        edge(canvas, top, left + width, height, h, w, true, false, width)
        edge(canvas, left + width, top + height, width, w, h, false, true, width + height)
        edge(canvas, top + height, left, height, h, w, true, true, 2 * width + height)
        if (used > 0) canvas.drawLines(lines, 0, used, paint)
    }

    private fun edge(
        canvas: Canvas, start: Float, cross: Float, length: Float,
        extent: Float, crossExtent: Float, vertical: Boolean, reverse: Boolean, phase: Float
    ) {
        if (cross < -1f || cross > crossExtent + 1f) return
        val origin = if (reverse) extent - start else start
        val first = maxOf(0f, origin)
        val end = minOf(extent, origin + length)
        if (end <= first) return
        var dash = first - (phase + (first - origin)) % 24f
        while (dash < end) {
            val a = maxOf(first, dash)
            val b = minOf(end, dash + 14f)
            if (a < b) {
                val p = if (reverse) extent - a else a
                val q = if (reverse) extent - b else b
                lines[used++] = if (vertical) cross else p
                lines[used++] = if (vertical) p else cross
                lines[used++] = if (vertical) cross else q
                lines[used++] = if (vertical) q else cross
                if (used == lines.size) {
                    canvas.drawLines(lines, 0, used, paint)
                    used = 0
                }
            }
            dash += 24f
        }
    }
}
