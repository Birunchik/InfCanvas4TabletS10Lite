package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.ViewportRaster
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Рисует экранный растр и добивает вскрывшиеся после пана полосы вектором.
 *
 * Растр покрывает видимую область с запасом. Внутри запаса на кадр — один `drawImage`.
 * Когда пан выходит за запас, появившиеся полосы рисуются вектором и одновременно
 * запрашивается новый растр (см. `ViewportRasterCache`) — поэтому картинка не пустеет
 * и не приходится перерисовывать весь экран.
 *
 * Полосы рисуются **после** растра и обрезаются `clipRect`, так что с рангом они
 * не пересекаются: порядок наложения внутри полосы сохраняется, а внутри растра —
 * тот, с которым он собирался.
 */
internal fun DrawScope.drawViewportRasterWithStrips(
    raster: ViewportRaster,
    viewport: ViewportState,
    canvasWidth: Float,
    canvasHeight: Float,
    visibleStrokes: List<Stroke>,
    pathCache: StrokeGeometryCache,
    scale: Float,
    minScreenSizePx: Float = 1.0f
) {
    val currentScale = viewport.scale
    val left = (raster.worldBounds.minX * currentScale + viewport.offsetX).toFloat()
    val top = (raster.worldBounds.minY * currentScale + viewport.offsetY).toFloat()
    val right = (raster.worldBounds.maxX * currentScale + viewport.offsetX).toFloat()
    val bottom = (raster.worldBounds.maxY * currentScale + viewport.offsetY).toFloat()

    val sameScale = abs(currentScale / raster.scale - 1.0) <= SCALE_EPS
    val dstOffset = IntOffset(left.roundToInt(), top.roundToInt())
    val dstSize = if (sameScale) {
        // 1:1: не даём округлению добавить лишний ресемплинг.
        IntSize(raster.image.width, raster.image.height)
    } else {
        IntSize(
            (right - left).roundToInt().coerceAtLeast(1),
            (bottom - top).roundToInt().coerceAtLeast(1)
        )
    }

    drawImage(
        image = raster.image,
        srcOffset = IntOffset(0, 0),
        srcSize = IntSize(raster.image.width, raster.image.height),
        dstOffset = dstOffset,
        dstSize = dstSize,
        filterQuality = if (sameScale) FilterQuality.None else FilterQuality.Low
    )

    val rasterScreen = Rect(
        left = dstOffset.x.toFloat(),
        top = dstOffset.y.toFloat(),
        right = dstOffset.x + dstSize.width.toFloat(),
        bottom = dstOffset.y + dstSize.height.toFloat()
    )
    forEachUncoveredRect(rasterScreen, canvasWidth, canvasHeight) { stripLeft, stripTop, stripRight, stripBottom ->
        if (stripRight - stripLeft < 1f || stripBottom - stripTop < 1f) return@forEachUncoveredRect
        clipRect(stripLeft, stripTop, stripRight, stripBottom) {
            val worldRect = WorldBounds(
                minX = viewport.screenToWorldX(stripLeft),
                minY = viewport.screenToWorldY(stripTop),
                maxX = viewport.screenToWorldX(stripRight),
                maxY = viewport.screenToWorldY(stripBottom)
            )
            drawStrokeLayersInWorldRect(
                visibleStrokes = visibleStrokes,
                pathCache = pathCache,
                scale = scale,
                minScreenSizePx = minScreenSizePx,
                worldRect = worldRect
            )
        }
    }
}

/**
 * Перебирает части экрана, не покрытые растр-прямоугольником: левую/правую полосы
 * на всю высоту и верхнюю/нижнюю — только между ними. Без аллокаций списка.
 */
internal inline fun forEachUncoveredRect(
    rasterScreen: Rect,
    canvasWidth: Float,
    canvasHeight: Float,
    action: (left: Float, top: Float, right: Float, bottom: Float) -> Unit
) {
    if (rasterScreen.left > 0f) {
        action(0f, 0f, min(rasterScreen.left, canvasWidth), canvasHeight)
    }
    if (rasterScreen.right < canvasWidth) {
        action(max(0f, rasterScreen.right), 0f, canvasWidth, canvasHeight)
    }
    val overlapLeft = max(0f, rasterScreen.left)
    val overlapRight = min(canvasWidth, rasterScreen.right)
    if (overlapRight <= overlapLeft) return
    if (rasterScreen.top > 0f) {
        action(overlapLeft, 0f, overlapRight, min(rasterScreen.top, canvasHeight))
    }
    if (rasterScreen.bottom < canvasHeight) {
        action(overlapLeft, max(0f, rasterScreen.bottom), overlapRight, canvasHeight)
    }
}

private const val SCALE_EPS = 1e-6
