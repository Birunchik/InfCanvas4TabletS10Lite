package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import kotlin.math.floor

// Все линии собираются в один Path и рисуются одним drawPath: drawLine на каждую — лишние
// вызовы канвы. Координаты screen-space, поэтому толщина линий не зависит от масштаба.
// Сетка однородная: без «основных» линий каждые 5 шагов (нет разделения на квадраты 5×5).
internal fun DrawScope.drawBatchedWorldGrid(
    viewportState: ViewportState,
    worldLeft: Double,
    worldTop: Double,
    worldRight: Double,
    worldBottom: Double,
    canvasWidth: Float,
    canvasHeight: Float,
    gridColor: Color,
    gridPath: Path
) {
    val fixedStep = 50.0
    val visibleColumns = (worldRight - worldLeft) / fixedStep
    // При зуме-ауте укрупняем шаг, чтобы число линий не росло как 1/scale.
    val effectiveStep =
        if (visibleColumns > MAX_GRID_COLUMNS) fixedStep * ZOOM_OUT_STEP_MULTIPLIER else fixedStep

    val firstGridX = floor(worldLeft / effectiveStep) * effectiveStep
    val firstGridY = floor(worldTop / effectiveStep) * effectiveStep

    gridPath.reset()

    var currentX = firstGridX
    while (currentX <= worldRight) {
        val screenX = viewportState.worldToScreenX(currentX)
        gridPath.moveTo(screenX, 0f)
        gridPath.lineTo(screenX, canvasHeight)
        currentX += effectiveStep
    }

    var currentY = firstGridY
    while (currentY <= worldBottom) {
        val screenY = viewportState.worldToScreenY(currentY)
        gridPath.moveTo(0f, screenY)
        gridPath.lineTo(canvasWidth, screenY)
        currentY += effectiveStep
    }

    drawPath(path = gridPath, color = gridColor, style = Stroke(width = 1f))
}

private const val MAX_GRID_COLUMNS = 250
private const val ZOOM_OUT_STEP_MULTIPLIER = 5
