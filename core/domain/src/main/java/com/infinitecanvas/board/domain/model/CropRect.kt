package com.infinitecanvas.board.domain.model

/**
 * Нормализованный прямоугольник обрезки изображения в координатах исходного
 * битмапа: (0,0) — левый верхний угол, (1,1) — правый нижний.
 *
 * Хранится всегда относительно ПОЛНОГО исходного битмапа (не относительно
 * предыдущей обрезки), поэтому рендерер может напрямую умножить значения на
 * размеры битмапа и получить src-прямоугольник для drawImage.
 */
data class CropRect(
    val minU: Float = 0f,
    val minV: Float = 0f,
    val maxU: Float = 1f,
    val maxV: Float = 1f
) {
    val width: Float get() = maxU - minU
    val height: Float get() = maxV - minV

    /** Вкладывает [inner] (заданный относительно этого прямоугольника) в полное изображение. */
    fun composed(inner: CropRect): CropRect = CropRect(
        minU = minU + inner.minU * width,
        minV = minV + inner.minV * height,
        maxU = minU + inner.maxU * width,
        maxV = minV + inner.maxV * height
    )

    companion object {
        /** Вся картинка целиком (без обрезки). */
        val FULL = CropRect(0f, 0f, 1f, 1f)
    }
}
