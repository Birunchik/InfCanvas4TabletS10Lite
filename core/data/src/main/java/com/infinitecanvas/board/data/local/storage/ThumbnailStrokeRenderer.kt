package com.infinitecanvas.board.data.local.storage

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.calculateWidth
import kotlin.math.hypot
import kotlin.math.max

internal object ThumbnailStrokeRenderer {
    fun draw(
        canvas: Canvas,
        stroke: Stroke,
        strokePaint: Paint,
        fillPaint: Paint,
        path: Path,
        invScale: Float
    ) {
        val points = stroke.points
        if (points.isEmpty()) return
        val brush = stroke.brush
        val minVisibleWidth = 1.35f * invScale

        // Highlighter рисуется через saveLayerAlpha с непрозрачным цветом: иначе
        // полупрозрачные сегменты складываются и на стыках появляются тёмные пятна.
        if (brush.type == BrushType.HIGHLIGHTER) {
            val layerAlpha = (brush.opacity.coerceIn(0.35f, 0.45f) * 255f)
                .toInt()
                .coerceIn(25, 255)
            val opaqueColor = (brush.colorArgb and 0x00FFFFFF) or (0xFF shl 24)

            if (points.size == 1) {
                val p = points[0]
                fillPaint.color = (brush.colorArgb and 0x00FFFFFF) or (layerAlpha shl 24)
                val r = max(brush.baseSize * 0.5f, minVisibleWidth * 0.5f)
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, fillPaint)
                return
            }

            path.reset()
            path.moveTo(points[0].x.toFloat(), points[0].y.toFloat())
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = ((prev.x + curr.x) * 0.5).toFloat()
                val midY = ((prev.y + curr.y) * 0.5).toFloat()
                path.quadTo(prev.x.toFloat(), prev.y.toFloat(), midX, midY)
            }
            val last = points.last()
            path.lineTo(last.x.toFloat(), last.y.toFloat())

            strokePaint.color = opaqueColor
            strokePaint.strokeWidth = max(brush.baseSize, minVisibleWidth)

            val saveCount = canvas.saveLayerAlpha(
                stroke.bounds.minX.toFloat(),
                stroke.bounds.minY.toFloat(),
                stroke.bounds.maxX.toFloat(),
                stroke.bounds.maxY.toFloat(),
                layerAlpha
            )
            try {
                canvas.drawPath(path, strokePaint)
            } finally {
                canvas.restoreToCount(saveCount)
            }
            return
        }

        val finalAlpha = (Color.alpha(brush.colorArgb) * brush.opacity)
            .toInt()
            .coerceIn(25, 255)
        val colorWithAlpha = (brush.colorArgb and 0x00FFFFFF) or (finalAlpha shl 24)

        if (points.size == 1) {
            val p = points[0]
            fillPaint.color = colorWithAlpha
            val r = max(brush.calculateWidth(p.pressure) * 0.5f, minVisibleWidth * 0.5f)
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, fillPaint)
            return
        }

        path.reset()
        buildVariableWidthOutline(points, brush, minVisibleWidth, path)
        fillPaint.color = colorWithAlpha
        canvas.drawPath(path, fillPaint)

        // Круглые торцы: у залитого контура торец плоский, а на холсте ручка
        // рисуется с Round cap. Два круга радиусом локальной ширины повторяют торец.
        val first = points.first()
        val last = points.last()
        canvas.drawCircle(
            first.x.toFloat(),
            first.y.toFloat(),
            max(brush.calculateWidth(first.pressure), minVisibleWidth) * 0.5f,
            fillPaint
        )
        canvas.drawCircle(
            last.x.toFloat(),
            last.y.toFloat(),
            max(brush.calculateWidth(last.pressure), minVisibleWidth) * 0.5f,
            fillPaint
        )
    }

    // Сглаживание pressure — низкочастотный фильтр: без него ширина дёргается
    // от сэмпла к сэмплу. Контур строится обходом точек слева и справа с общей нормалью.
    private fun buildVariableWidthOutline(
        points: List<StrokePoint>,
        brush: Brush,
        minWidth: Float,
        outPath: Path
    ) {
        val n = points.size
        val fullWidths = FloatArray(n)
        var smoothedPressure = points[0].pressure.coerceIn(0.05f, 1f)

        for (i in 0 until n) {
            val rawPressure = points[i].pressure.coerceIn(0.05f, 1f)
            smoothedPressure = if (i == 0) {
                rawPressure
            } else {
                smoothedPressure * 0.68f + rawPressure * 0.32f
            }
            fullWidths[i] = max(brush.calculateWidth(smoothedPressure), minWidth)
        }

        for (i in 0 until n) {
            val curr = points[i]
            val prev = if (i > 0) points[i - 1] else curr
            val next = if (i < n - 1) points[i + 1] else curr

            var dx = (next.x - prev.x).toFloat()
            var dy = (next.y - prev.y).toFloat()
            val len = hypot(dx, dy)
            if (len > 1e-4f) {
                dx /= len
                dy /= len
            } else {
                dx = 1f
                dy = 0f
            }

            val hw = fullWidths[i] * 0.5f
            val lx = curr.x.toFloat() - dy * hw
            val ly = curr.y.toFloat() + dx * hw
            if (i == 0) outPath.moveTo(lx, ly) else outPath.lineTo(lx, ly)
        }

        for (i in n - 1 downTo 0) {
            val curr = points[i]
            val prev = if (i > 0) points[i - 1] else curr
            val next = if (i < n - 1) points[i + 1] else curr

            var dx = (next.x - prev.x).toFloat()
            var dy = (next.y - prev.y).toFloat()
            val len = hypot(dx, dy)
            if (len > 1e-4f) {
                dx /= len
                dy /= len
            } else {
                dx = 1f
                dy = 0f
            }

            val hw = fullWidths[i] * 0.5f
            val rx = curr.x.toFloat() + dy * hw
            val ry = curr.y.toFloat() - dx * hw
            outPath.lineTo(rx, ry)
        }
        outPath.close()
    }
}
