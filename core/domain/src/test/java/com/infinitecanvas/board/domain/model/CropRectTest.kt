package com.infinitecanvas.board.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CropRectTest {

    @Test
    fun `width and height derive from normalized coords`() {
        val rect = CropRect(0.1f, 0.2f, 0.9f, 0.8f)

        assertThat(rect.width).isWithin(1e-5f).of(0.8f)
        assertThat(rect.height).isWithin(1e-5f).of(0.6f)
    }

    @Test
    fun `FULL composed with inner returns inner`() {
        val inner = CropRect(0.25f, 0.5f, 0.75f, 1.0f)

        assertThat(CropRect.FULL.composed(inner)).isEqualTo(inner)
    }

    @Test
    fun `composed maps inner into parent space`() {
        // Родитель — правая нижняя четверть полного изображения.
        val parent = CropRect(0.5f, 0.5f, 1.0f, 1.0f)
        // Inner — левая верхняя половина родителя → в полном изображении это (0.5..0.75, 0.5..0.75).
        val inner = CropRect(0f, 0f, 0.5f, 0.5f)

        val result = parent.composed(inner)

        assertThat(result.minU).isWithin(1e-6f).of(0.5f)
        assertThat(result.minV).isWithin(1e-6f).of(0.5f)
        assertThat(result.maxU).isWithin(1e-6f).of(0.75f)
        assertThat(result.maxV).isWithin(1e-6f).of(0.75f)
    }
}
