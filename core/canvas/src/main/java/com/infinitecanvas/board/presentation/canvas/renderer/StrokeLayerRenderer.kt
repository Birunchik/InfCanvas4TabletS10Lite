package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache

// Бюджет отрисовываемых штрихов на кадр. При превышении порог minScreenSizePx растёт
// линейно, ограничивая число drawPath и пересборок Path при отдалении. Замер на доске
// «1» (3208 штрихов) показал 94.7% тормозящих кадров именно из-за числа команд отрисовки.
internal const val MAX_STROKES_PER_FRAME = 1500

// Адаптивный порог видимости штриха: пока видимых штрихов не больше бюджета, рисуем
// по базовому порогу (суб-пиксельные отбрасываются); сверх бюджета порог растёт
// линейно, и рисуются только самые крупные штрихи — работа на кадр ограничена сверху.
internal fun adaptiveMinScreenSizePx(
    visibleCount: Int,
    budget: Int = MAX_STROKES_PER_FRAME,
    baseSizePx: Float = 1f
): Float {
    if (visibleCount <= budget) return baseSizePx
    return baseSizePx * visibleCount / budget
}

// Штрих крупнее порога на экране: при сильном отдалении он суб-пиксельный (невидим),
// и гонять для него drawPath/saveLayer на кадр бессмысленно.
private fun isVisibleOnScreen(stroke: Stroke, scale: Float, minScreenSizePx: Float): Boolean {
    val w = stroke.bounds.width.toFloat() * scale
    val h = stroke.bounds.height.toFloat() * scale
    return w >= minScreenSizePx || h >= minScreenSizePx
}

// Два прохода, highlighters первыми: они полупрозрачные и должны лежать под остальными,
// порядок задаёт тип кисти, а не id.
internal fun DrawScope.drawStrokeLayers(
    visibleStrokes: List<Stroke>,
    pathCache: StrokeGeometryCache,
    scale: Float = 1.0f,
    minScreenSizePx: Float = 1.0f
) {
    val effectiveMinSizePx = adaptiveMinScreenSizePx(
        visibleCount = visibleStrokes.size,
        baseSizePx = minScreenSizePx
    )
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.brush.type == BrushType.HIGHLIGHTER &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.brush.type != BrushType.HIGHLIGHTER &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
}

/**
 * Рисует штрихи, пересекающие [worldRect], в обычном порядке (highlighter'ы первыми).
 *
 * Нужен для полос, вскрывшихся из-под экранного растра: `clipRect` уже ограничивает
 * вывод, а эта функция не гоняет drawPath для штрихов, которых в полосе нет.
 */
internal fun DrawScope.drawStrokeLayersInWorldRect(
    visibleStrokes: List<Stroke>,
    pathCache: StrokeGeometryCache,
    scale: Float,
    minScreenSizePx: Float,
    worldRect: WorldBounds
) {
    val effectiveMinSizePx = adaptiveMinScreenSizePx(
        visibleCount = visibleStrokes.size,
        baseSizePx = minScreenSizePx
    )
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.brush.type == BrushType.HIGHLIGHTER &&
            strokeIntersects(stroke, worldRect) &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.brush.type != BrushType.HIGHLIGHTER &&
            strokeIntersects(stroke, worldRect) &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
}

private fun strokeIntersects(stroke: Stroke, rect: WorldBounds): Boolean {
    val bounds = stroke.bounds
    if (bounds.maxX < rect.minX || bounds.minX > rect.maxX) return false
    if (bounds.maxY < rect.minY || bounds.minY > rect.maxY) return false
    return true
}

/**
 * Рисует видимые штрихи, **кроме** выделенных — содержимое статического слоя во время
 * перетаскивания выделения.
 *
 * Выделенные штрихи рисует [drawDraggedSelection] в отдельном (динамическом) слое со
 * сдвигом драга, поэтому здесь они пропускаются: иначе на экране были бы две копии —
 * «призрак» на старом месте и сдвинутая.
 */
internal fun DrawScope.drawBaseStrokes(
    visibleStrokes: List<Stroke>,
    selectedStrokeIds: Set<Long>,
    pathCache: StrokeGeometryCache,
    scale: Float = 1.0f,
    minScreenSizePx: Float = 1.0f
) {
    val effectiveMinSizePx = adaptiveMinScreenSizePx(
        visibleCount = visibleStrokes.size,
        baseSizePx = minScreenSizePx
    )
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.id in selectedStrokeIds) continue
        if (stroke.brush.type == BrushType.HIGHLIGHTER &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.id in selectedStrokeIds) continue
        if (stroke.brush.type != BrushType.HIGHLIGHTER &&
            isVisibleOnScreen(stroke, scale, effectiveMinSizePx)
        ) {
            drawCachedGeometry(pathCache.getOrBuild(stroke))
        }
    }
}

/**
 * Рисует **только выделенные** штрихи со сдвигом драга — динамический слой поверх
 * статического (фон/штрихи без выделения).
 *
 * Выделение обычно занимает десятки штрихов из тысяч, поэтому кадр драга — это
 * перерисовка маленького слоя, а сцена под ним берётся из кэша.
 * Порядок внутри выделения сохранён: highlighter'ы (им нужен `saveLayer`) первыми.
 */
internal fun DrawScope.drawDraggedSelection(
    visibleStrokes: List<Stroke>,
    selectedStrokeIds: Set<Long>,
    selectionDragDx: Double,
    selectionDragDy: Double,
    pathCache: StrokeGeometryCache,
    draggedStrokesBuffer: MutableList<Stroke>
) {
    draggedStrokesBuffer.clear()
    for (i in visibleStrokes.indices) {
        val stroke = visibleStrokes[i]
        if (stroke.id in selectedStrokeIds) {
            draggedStrokesBuffer.add(stroke)
        }
    }
    if (draggedStrokesBuffer.isEmpty()) return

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
