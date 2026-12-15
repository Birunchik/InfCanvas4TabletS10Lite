package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.infinitecanvas.board.domain.model.ViewportState
import kotlin.math.floor

// Four floats per segment, plus room for both edges on each axis.
internal class GridLines {
    val points = FloatArray(8 * (MAX_GRID_COLUMNS + 2))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
}

internal fun DrawScope.drawBatchedWorldGrid(
    viewportState: ViewportState,
    worldLeft: Double,
    worldTop: Double,
    worldRight: Double,
    worldBottom: Double,
    canvasWidth: Float,
    canvasHeight: Float,
    gridColor: Color,
    gridLines: GridLines
) {
    val extent = maxOf(worldRight - worldLeft, worldBottom - worldTop)
    if (!extent.isFinite()) return
    var step = 50.0
    while (extent > step * MAX_GRID_COLUMNS) step *= ZOOM_OUT_STEP_MULTIPLIER

    val points = gridLines.points
    var count = 0
    val firstX = floor(worldLeft / step) * step
    val firstY = floor(worldTop / step) * step
    for (i in 0..MAX_GRID_COLUMNS + 1) {
        val x = firstX + i * step
        if (x > worldRight) break
        val screenX = viewportState.worldToScreenX(x)
        points[count++] = screenX
        points[count++] = 0f
        points[count++] = screenX
        points[count++] = canvasHeight
    }
    for (i in 0..MAX_GRID_COLUMNS + 1) {
        val y = firstY + i * step
        if (y > worldBottom) break
        val screenY = viewportState.worldToScreenY(y)
        points[count++] = 0f
        points[count++] = screenY
        points[count++] = canvasWidth
        points[count++] = screenY
    }
    gridLines.paint.color = gridColor.toArgb()
    drawIntoCanvas { it.nativeCanvas.drawLines(points, 0, count, gridLines.paint) }
}

private const val MAX_GRID_COLUMNS = 250
private const val ZOOM_OUT_STEP_MULTIPLIER = 5
