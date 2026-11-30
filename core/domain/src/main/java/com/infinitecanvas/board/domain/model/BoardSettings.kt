package com.infinitecanvas.board.domain.model

/**
 * Настройки доски, которые сохраняются вместе с контентом (палитра и размер
 * кисти). Это не геометрия и не метаданные списка досок, а «инструментарий»
 * конкретной доски, поэтому живёт рядом с [BoardDocument].
 */
data class BoardSettings(
    val palette: List<Int> = DEFAULT_PALETTE,
    val brushSize: Float = DEFAULT_BRUSH_SIZE
) {
    companion object {
        /** Базовые цвета новой доски; первый цвет — закреплённый. */
        val DEFAULT_PALETTE: List<Int> = listOf(
            0xFF1A1C1E.toInt(),
            0xFFD93025.toInt(),
            0xFF1A73E8.toInt(),
            0xFF1E8E3E.toInt()
        )

        /** Дефолтный размер кисти в world px (совпадает с BoardToolController). */
        const val DEFAULT_BRUSH_SIZE: Float = 4f
    }
}
