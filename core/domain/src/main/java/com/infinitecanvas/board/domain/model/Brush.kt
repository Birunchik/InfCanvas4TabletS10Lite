package com.infinitecanvas.board.domain.model

import com.infinitecanvas.board.domain.model.BrushDefaults.HIGHLIGHTER_WIDTH_MULTIPLIER
import com.infinitecanvas.board.domain.model.BrushDefaults.MIN_STROKE_WIDTH

// Типы кистей. В файл доски пишется стабильный код типа (см. BoardFileStorage),
// а не ordinal, поэтому переставлять константы безопасно — менять сами коды нельзя.
enum class BrushType {
    BALLPOINT,     // Ручка
    HIGHLIGHTER    // Выделитель
}

// Итоговая прозрачность = alpha(colorArgb) * opacity; highlighter дополнительно
// зажимает opacity в 0.35..0.45, поэтому значение из UI не стоит считать точным.
data class Brush(
    val type: BrushType = BrushType.BALLPOINT,
    val colorArgb: Int = 0xFF1A1C1E.toInt(),
    val baseSize: Float = 4f,
    val opacity: Float = 1f
)

// Ширина возвращается в world px: при рендере её умножает масштаб трансформа,
// поэтому zoom здесь не учитывается.
fun Brush.calculateWidth(pressure: Float): Float {
    val p = pressure.coerceIn(0f, 1f)
    return when (type) {
        BrushType.BALLPOINT -> baseSize * (0.95f + p * 0.10f)
        BrushType.HIGHLIGHTER -> baseSize * HIGHLIGHTER_WIDTH_MULTIPLIER
    }.coerceAtLeast(MIN_STROKE_WIDTH)
}
