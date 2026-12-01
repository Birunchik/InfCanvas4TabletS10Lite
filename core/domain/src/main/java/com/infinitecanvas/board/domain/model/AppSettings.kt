package com.infinitecanvas.board.domain.model

/**
 * Глобальные настройки приложения (не путать с [BoardSettings] — те про одну доску).
 * Хранятся отдельно от досок и переключаются в настройках.
 */
data class AppSettings(
    /** Ручка удаляет штрих, если перечеркнула его несколько раз. */
    val scribbleEraseEnabled: Boolean = true,
    /** Воздушное выделение/удаление при зажатой кнопке S-Pen (hover). */
    val airSelectDeleteEnabled: Boolean = true
)
