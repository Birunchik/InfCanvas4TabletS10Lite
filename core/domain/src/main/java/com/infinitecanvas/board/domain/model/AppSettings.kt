package com.infinitecanvas.board.domain.model

/**
 * Глобальные настройки приложения (не путать с [BoardSettings] — те про одну доску).
 * Хранятся отдельно от досок и переключаются в настройках.
 */
data class AppSettings(
    /** Ручка удаляет штрих, если перечеркнула его несколько раз. */
    val scribbleEraseEnabled: Boolean = true,
    /** Воздушное выделение/удаление при зажатой кнопке S-Pen (hover). */
    val airSelectDeleteEnabled: Boolean = true,
    /** До первого выбора число колонок зависит от ширины библиотеки. */
    val boardGrid: BoardGridSize? = null
)

enum class BoardGridSize(val columns: Int) {
    TWO(2), THREE(3), FOUR(4);

    companion object {
        fun fromColumns(columns: Int): BoardGridSize? = entries.firstOrNull { it.columns == columns }
    }
}
