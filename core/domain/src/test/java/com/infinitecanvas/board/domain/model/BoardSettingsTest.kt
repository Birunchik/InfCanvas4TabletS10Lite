package com.infinitecanvas.board.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BoardSettingsTest {

    private fun Int.red() = (this ushr 16) and 0xFF
    private fun Int.green() = (this ushr 8) and 0xFF
    private fun Int.blue() = this and 0xFF
    private fun Int.alpha() = (this ushr 24) and 0xFF

    @Test
    fun `default palette is five opaque distinct colors`() {
        val palette = BoardSettings.DEFAULT_PALETTE

        assertThat(palette).hasSize(5)
        // Полупрозрачные цвета в палитре давали бы «выцветшие» мазки без ведома пользователя.
        assertThat(palette.map { it.alpha() }).containsExactly(0xFF, 0xFF, 0xFF, 0xFF, 0xFF)
        assertThat(palette.toSet()).hasSize(palette.size)
    }

    @Test
    fun `default palette order is black red yellow green blue`() {
        val (black, red, yellow, green, blue) = BoardSettings.DEFAULT_PALETTE

        // Чёрный: все каналы тёмные.
        assertThat(maxOf(black.red(), black.green(), black.blue())).isLessThan(0x40)
        // Красный: доминирует красный канал.
        assertThat(red.red()).isGreaterThan(red.green())
        assertThat(red.red()).isGreaterThan(red.blue())
        // Жёлтый: красный и зелёный высокие, синий — самый слабый.
        assertThat(yellow.red()).isGreaterThan(yellow.blue())
        assertThat(yellow.green()).isGreaterThan(yellow.blue())
        // Зелёный: доминирует зелёный канал.
        assertThat(green.green()).isGreaterThan(green.red())
        assertThat(green.green()).isGreaterThan(green.blue())
        // Синий: доминирует синий канал.
        assertThat(blue.blue()).isGreaterThan(blue.red())
        assertThat(blue.blue()).isGreaterThan(blue.green())
    }

    @Test
    fun `default settings use the default palette`() {
        assertThat(BoardSettings().palette).isEqualTo(BoardSettings.DEFAULT_PALETTE)
    }
}
