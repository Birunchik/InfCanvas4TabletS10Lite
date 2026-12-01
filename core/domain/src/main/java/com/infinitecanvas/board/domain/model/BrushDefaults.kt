package com.infinitecanvas.board.domain.model

/**
 * Физические константы кистей, не зависящие от платформы.
 * Используются как рендерером (отрисовка), так и Quadtree (hit-testing).
 */
object BrushDefaults {

    const val HIGHLIGHTER_WIDTH_MULTIPLIER = 6.0f
    // Диагональный скос кончика (60°): горизонтальный штрих (слева направо) выходит
    // шире, чем вертикальный (сверху вниз), сохраняя наклон маркера.
    const val HIGHLIGHTER_CHISEL_ANGLE_DEG = 60f

    /** Минимальная видимая ширина штриха (мир, px). */
    const val MIN_STROKE_WIDTH = 0.5f
}
