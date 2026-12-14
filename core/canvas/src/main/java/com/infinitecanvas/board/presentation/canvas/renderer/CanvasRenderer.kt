package com.infinitecanvas.board.presentation.canvas.renderer

import android.graphics.Matrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import com.infinitecanvas.board.presentation.canvas.geometry.CachedStrokeGeometry
import com.infinitecanvas.board.domain.model.BrushDefaults.HIGHLIGHTER_CHISEL_ANGLE_DEG
import java.util.concurrent.ConcurrentHashMap

// Main and raster workers mutate alpha independently.
private val layerPaint = ThreadLocal.withInitial { Paint() }

// Chisel-матрица: растягивает путь по Y в 4.5 раза в системе, повёрнутой на угол
// HIGHLIGHTER_CHISEL_ANGLE_DEG, а при отрисовке масштаб сжимается обратно той же
// парой поворотов. Угол 60° даёт диагональный скос, при котором горизонтальный
// штрих шире вертикального.
private val forwardChiselMatrix = Matrix().apply {
    postRotate(-HIGHLIGHTER_CHISEL_ANGLE_DEG)
    postScale(1f, 4.5f)
    postRotate(HIGHLIGHTER_CHISEL_ANGLE_DEG)
}

internal fun applyChiselForwardTransform(path: Path) {
    path.asAndroidPath().transform(forwardChiselMatrix)
}

// --- Кэш для обычных Stroke (спасает от аллокаций Paint на каждый кадр) ---
// Ключ — ширина: она своя у каждого штриха, поэтому HashMap, а не одно поле.
// ConcurrentHashMap: getOrPut вызывается и из фоновой генерации растра
// (BoardRasterCache), и из draw-фазы векторной отрисовки — нужен потокобезопасный доступ.
private val strokeCache = ConcurrentHashMap<Float, Stroke>()

private fun getStroke(width: Float): Stroke {
    return strokeCache.getOrPut(width) {
        Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
}

internal fun DrawScope.drawCachedGeometry(geom: CachedStrokeGeometry) {
    val dotCenter = geom.singleDotCenter
    if (dotCenter != null) {
        // Точка рисуется кружком: Path у неё пустой, и без раннего возврата мы бы попали в дорогие ветки впустую.
        drawCircle(
            color = geom.color,
            radius = geom.singleDotRadius,
            center = dotCenter
        )
        return
    }

    if (geom.isHighlighter) {
        // Rect и непрозрачный цвет предвычислены в buildGeometry (инвариант:
        // в draw-фазе аллокации запрещены), здесь только чтение из кэша.
        val layerBounds = geom.layerBounds!!
        val opaqueColor = geom.opaqueColor!!
        val highlighterLayerPaint = checkNotNull(layerPaint.get())
        highlighterLayerPaint.alpha = geom.color.alpha

        // saveLayer на каждый highlighter дорог (отдельный слой), но без него полупрозрачный штрих
        // темнел бы на самопересечениях: рисуем непрозрачным цветом в слой с alpha.
        drawIntoCanvas { canvas ->
            canvas.saveLayer(layerBounds, highlighterLayerPaint)
            try {
                withTransform({
                    rotate(degrees = HIGHLIGHTER_CHISEL_ANGLE_DEG, pivot = Offset.Zero)
                    scale(scaleX = 1f, scaleY = 1f / 4.5f, pivot = Offset.Zero)
                    rotate(degrees = -HIGHLIGHTER_CHISEL_ANGLE_DEG, pivot = Offset.Zero)
                }) {
                    drawPath(
                        path = geom.path,
                        color = opaqueColor,
                        style = Stroke(
                            width = geom.strokeWidth,
                            cap = StrokeCap.Square,
                            join = StrokeJoin.Round
                        )
                    )
                }
            } finally {
                canvas.restore()
            }
        }
        return
    }

    // --- Обычная отрисовка (ручка) ---
    drawPath(
        path = geom.path,
        color = geom.color,
        style = getStroke(geom.strokeWidth) // Используем кэш
    )
}
