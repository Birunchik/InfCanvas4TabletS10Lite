package com.infinitecanvas.board.presentation.canvas.geometry

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.model.calculateWidth
import com.infinitecanvas.board.presentation.canvas.renderer.applyChiselForwardTransform

// Путь не создаём внутри: активный штрих переиспользует renderState.activePath,
// поэтому функция обязана начинать с reset и целиком перезаписывать targetPath.
internal fun buildGeometry(
    stroke: Stroke,
    targetPath: Path
): CachedStrokeGeometry {
    val rawPoints = stroke.points
    val brush = stroke.brush
    val baseColor = Color(brush.colorArgb)
    val isHighlighter = brush.type == BrushType.HIGHLIGHTER
    // Альфу highlighters зажимаем в 0.35–0.45: при полной альфе перекрытия выглядели бы как плотный маркер.
    val effectiveAlpha = if (isHighlighter) {
        brush.opacity.coerceIn(0.35f, 0.45f)
    } else {
        brush.opacity
    }
    val strokeColor = baseColor.copy(alpha = effectiveAlpha)

    val effectiveWidth = brush.calculateWidth(pressure = 0.5f)
    // Bounds highlighters расширяем на 0.85 ширины: chisel-трансформ растягивает путь по Y,
    // и по исходным bounds отсечение обрезало бы концы штриха.
    val effectiveBounds = if (isHighlighter) {
        val extraPad = (effectiveWidth * 0.85)
        WorldBounds(
            minX = stroke.bounds.minX - extraPad,
            minY = stroke.bounds.minY - extraPad,
            maxX = stroke.bounds.maxX + extraPad,
            maxY = stroke.bounds.maxY + extraPad
        )
    } else {
        stroke.bounds
    }

    targetPath.reset()
    val n = rawPoints.size

    if (n == 1) {
        val p = rawPoints[0]
        if (isHighlighter) {
            targetPath.moveTo(p.x.toFloat(), p.y.toFloat())
            targetPath.lineTo(p.x.toFloat() + 0.5f, p.y.toFloat())
            applyChiselForwardTransform(targetPath)
            return CachedStrokeGeometry(
                sourceBounds = stroke.bounds,
                bounds = effectiveBounds,
                path = targetPath,
                color = strokeColor,
                isHighlighter = true,
                strokeWidth = effectiveWidth,
                brushType = brush.type,
                layerBounds = Rect(
                    effectiveBounds.minX.toFloat(),
                    effectiveBounds.minY.toFloat(),
                    effectiveBounds.maxX.toFloat(),
                    effectiveBounds.maxY.toFloat()
                ),
                opaqueColor = strokeColor.copy(alpha = 1f)
            )
        }
        return CachedStrokeGeometry(
            sourceBounds = stroke.bounds,
            bounds = effectiveBounds,
            path = targetPath,
            color = strokeColor,
            isHighlighter = false,
            singleDotCenter = Offset(p.x.toFloat(), p.y.toFloat()),
            singleDotRadius = brush.calculateWidth(p.pressure) * 0.5f,
            brushType = brush.type
        )
    }

    val scratch = threadLocalScratchBuffers.get()!!
    scratch.ensureCapacity(n)

    try {
        smoothCoordinatesIntoScratch(rawPoints, n, scratch)
        val sx = scratch.xs1
        val sy = scratch.ys1

        return when (brush.type) {
            BrushType.HIGHLIGHTER -> {
                buildSmoothQuadraticPathFromArrays(sx, sy, n, targetPath)
                applyChiselForwardTransform(targetPath)
                CachedStrokeGeometry(
                    sourceBounds = stroke.bounds,
                    bounds = effectiveBounds,
                    path = targetPath,
                    color = strokeColor,
                    isHighlighter = true,
                    strokeWidth = effectiveWidth,
                    brushType = brush.type,
                    layerBounds = Rect(
                        effectiveBounds.minX.toFloat(),
                        effectiveBounds.minY.toFloat(),
                        effectiveBounds.maxX.toFloat(),
                        effectiveBounds.maxY.toFloat()
                    ),
                    opaqueColor = strokeColor.copy(alpha = 1f)
                )
            }

            BrushType.BALLPOINT -> {
                buildSmoothQuadraticPathFromArrays(sx, sy, n, targetPath)
                var pressureSum = 0f
                for (i in 0 until n) {
                    pressureSum += rawPoints[i].pressure
                }
                val width = brush.calculateWidth(pressureSum / n)
                CachedStrokeGeometry(
                    sourceBounds = stroke.bounds,
                    bounds = effectiveBounds,
                    path = targetPath,
                    color = strokeColor,
                    isHighlighter = false,
                    strokeWidth = width,
                    brushType = brush.type
                )
            }
        }
    } finally {
        scratch.trimIfOversized()
    }
}

// Два прохода box-фильтра 1-2-1: первый — в xs2, второй возвращает результат в xs1.
// Края не сглаживаем, иначе штрих «уезжал» бы с точки касания.
private fun smoothCoordinatesIntoScratch(
    raw: List<StrokePoint>,
    n: Int,
    scratch: GeometryScratchBuffers
) {
    val x1 = scratch.xs1
    val y1 = scratch.ys1
    for (i in 0 until n) {
        val pt = raw[i]
        x1[i] = pt.x.toFloat()
        y1[i] = pt.y.toFloat()
    }
    if (n < 3) return

    val x2 = scratch.xs2
    val y2 = scratch.ys2

    x2[0] = x1[0]
    y2[0] = y1[0]
    for (i in 1 until n - 1) {
        x2[i] = x1[i - 1] * 0.25f + x1[i] * 0.50f + x1[i + 1] * 0.25f
        y2[i] = y1[i - 1] * 0.25f + y1[i] * 0.50f + y1[i + 1] * 0.25f
    }
    x2[n - 1] = x1[n - 1]
    y2[n - 1] = y1[n - 1]

    for (i in 1 until n - 1) {
        x1[i] = x2[i - 1] * 0.25f + x2[i] * 0.50f + x2[i + 1] * 0.25f
        y1[i] = y2[i - 1] * 0.25f + y2[i] * 0.50f + y2[i + 1] * 0.25f
    }
}

// Несмотря на имя, путь собирается lineTo: точки уже сглажены предыдущим проходом,
// и кривые Безье здесь только увеличили бы стоимость растеризации на длинных штрихах.
private fun buildSmoothQuadraticPathFromArrays(
    xs: FloatArray,
    ys: FloatArray,
    n: Int,
    outPath: Path
) {
    outPath.moveTo(xs[0], ys[0])
    for (i in 1 until n) {
        outPath.lineTo(xs[i], ys[i])
    }
}
