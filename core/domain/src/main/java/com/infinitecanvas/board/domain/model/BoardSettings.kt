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
        /**
         * Базовые цвета новой доски: чёрный, красный, жёлтый, зелёный, синий.
         * Первый цвет — закреплённый (его нельзя удалить или перекрасить).
         * Оттенки приглушённые, чтобы не резать глаз на светлом холсте.
         */
        val DEFAULT_PALETTE: List<Int> = listOf(
            0xFF20232A.toInt(), // чёрный
            0xFFD9534F.toInt(), // красный
            0xFFF0C04A.toInt(), // жёлтый
            0xFF42A05F.toInt(), // зелёный
            0xFF3F7DD9.toInt()  // синий
        )

        /** Дефолтный размер кисти в world px (совпадает с BoardToolController). */
        const val DEFAULT_BRUSH_SIZE: Float = 4f
    }
}
