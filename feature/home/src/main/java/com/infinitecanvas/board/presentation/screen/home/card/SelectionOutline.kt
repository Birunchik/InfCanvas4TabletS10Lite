package com.infinitecanvas.board.presentation.screen.home.card

import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun Modifier.selectionOutline(
    radius: Dp,
    progress: State<Float>
) = drawWithCache {
    val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
    val inset = stroke.width / 2
    val right = size.width - inset
    val bottom = size.height - inset
    val diameter = (radius.toPx() - inset) * 2
    val startCorner = Rect(right - diameter, inset, right, inset + diameter)
    // Начало и конец контура совпадают посередине правого верхнего скругления.
    val outline = Path().apply {
        arcTo(startCorner, -45f, 45f, true)
        arcTo(Rect(right - diameter, bottom - diameter, right, bottom), 0f, 90f, false)
        arcTo(Rect(inset, bottom - diameter, inset + diameter, bottom), 90f, 90f, false)
        arcTo(Rect(inset, inset, inset + diameter, inset + diameter), 180f, 90f, false)
        arcTo(startCorner, 270f, 45f, false)
        close()
    }
    val measure = PathMeasure().apply { setPath(outline, true) }
    val visible = Path()
    onDrawWithContent {
        drawContent()
        val fraction = progress.value
        if (fraction >= 1f) {
            drawPath(outline, Color.Black, style = stroke)
        } else if (fraction > 0f) {
            val distance = measure.length * fraction / 2
            // Рисуем ветви отдельно: следующий getSegment может перезаписать путь.
            visible.reset()
            measure.getSegment(0f, distance, visible, true)
            drawPath(visible, Color.Black, style = stroke)
            visible.reset()
            measure.getSegment(measure.length - distance, measure.length, visible, true)
            drawPath(visible, Color.Black, style = stroke)
        }
    }
}
