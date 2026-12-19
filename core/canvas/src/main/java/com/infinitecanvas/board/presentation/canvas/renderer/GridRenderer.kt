package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.graphics.Color
import android.graphics.Paint
import android.os.Build
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.infinitecanvas.board.domain.model.ViewportState
import kotlin.math.floor

internal class GridLines(hardware: Boolean = false) {
    val shader = if (hardware && Build.VERSION.SDK_INT >= 33) {
        try {
            GridShader()
        } catch (_: IllegalArgumentException) {
            // A device rejecting the shader can still draw the regular grid.
            null
        }
    } else null
    // Four floats per segment, plus room for both edges on each axis.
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
    val spacing = (step * viewportState.scale).toFloat()
    // Keep shader coordinates near the viewport even on very large boards.
    if (Build.VERSION.SDK_INT >= 33 && spacing in 2f..48f &&
        gridLines.shader != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated
    ) {
        gridLines.shader.draw(
            drawContext.canvas.nativeCanvas, canvasWidth, canvasHeight,
            viewportState.worldToScreenX(firstX), viewportState.worldToScreenY(firstY),
            spacing, gridColor.toArgb()
        )
        return
    }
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
