package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.presentation.canvas.StrokeGeometryCache

// Два прохода, highlighters первыми: они полупрозрачные и должны лежать под остальными,
// порядок задаёт тип кисти, а не id.
internal fun DrawScope.drawStrokeLayers(
    visibleStrokes: List<Stroke>,
    selectedStrokeIds: Set<Long>,
    isDraggingNow: Boolean,
    selectionDragDx: Double,
    selectionDragDy: Double,
    pathCache: StrokeGeometryCache,
    draggedStrokesBuffer: MutableList<Stroke>,
    scale: Float = 1.0f,
    minScreenSizePx: Float = 1.0f
) {
    // LOD: при сильном отдалении штрих становится суб-пиксельным (невидимым) — пропускаем,
    // чтобы не гонять тысячи drawPath/saveLayer на кадр при панорамировании.
    fun isVisible(stroke: Stroke): Boolean {
        val w = stroke.bounds.width.toFloat() * scale
        val h = stroke.bounds.height.toFloat() * scale
        return w >= minScreenSizePx || h >= minScreenSizePx
    }

    if (!isDraggingNow) {
        for (i in visibleStrokes.indices) {
            val stroke = visibleStrokes[i]
            if (stroke.brush.type == BrushType.HIGHLIGHTER && isVisible(stroke)) {
                drawCachedGeometry(pathCache.getOrBuild(stroke))
            }
        }
        for (i in visibleStrokes.indices) {
            val stroke = visibleStrokes[i]
            if (stroke.brush.type != BrushType.HIGHLIGHTER && isVisible(stroke)) {
                drawCachedGeometry(pathCache.getOrBuild(stroke))
            }
        }
        return
    }

    // При драге выделенные штрихи вынимаются из общего прохода и рисуются последними,
    // иначе они были бы под невыделенными соседями.
    draggedStrokesBuffer.clear()
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.id in selectedStrokeIds) {
            draggedStrokesBuffer.add(stroke)
        } else if (stroke.brush.type == BrushType.HIGHLIGHTER) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.id !in selectedStrokeIds && stroke.brush.type != BrushType.HIGHLIGHTER) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }

    if (draggedStrokesBuffer.isNotEmpty()) {
        withTransform({
            translate(selectionDragDx.toFloat(), selectionDragDy.toFloat())
        }) {
            for (i in draggedStrokesBuffer.indices) {
                val stroke = draggedStrokesBuffer[i]
                if (stroke.brush.type == BrushType.HIGHLIGHTER) {
                    drawCachedGeometry(pathCache.getOrBuild(stroke))
                }
            }
            for (i in draggedStrokesBuffer.indices) {
                val stroke = draggedStrokesBuffer[i]
                if (stroke.brush.type != BrushType.HIGHLIGHTER) {
                    drawCachedGeometry(pathCache.getOrBuild(stroke))
                }
            }
        }
    }
}
