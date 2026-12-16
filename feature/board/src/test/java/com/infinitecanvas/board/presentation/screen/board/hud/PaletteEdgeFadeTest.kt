package com.infinitecanvas.board.presentation.screen.board.hud

import androidx.compose.ui.graphics.Color
import com.infinitecanvas.board.domain.model.BoardSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Правило появления «размытия» на краях ленты пресетов: слева — когда лента
 * прокручена от начала, справа — только если цвета реально скрыты справа.
 * Сама анимация (animateFloatAsState) проверяется визуально, здесь — цель альфы.
 */
class PaletteEdgeFadeTest {

    @Test
    fun checkInk_staysWhiteOnDefaultColorsExceptYellow() {
        val palette = BoardSettings.DEFAULT_PALETTE
        assertEquals(
            listOf(Color.White, Color.White, Color.Black, Color.White, Color.White),
            palette.map { swatchCheckInk(Color(it), Color.White) }
        )
    }

    @Test
    fun checkInk_accountsForToolbarBehindTransparentColor() {
        val translucent = Color.Black.copy(alpha = 0.2f)
        assertEquals(Color.Black, swatchCheckInk(translucent, Color.White))
        assertEquals(Color.White, swatchCheckInk(translucent, Color.Black))
    }

    @Test
    fun startFade_isOffAtStartOfRibbon() {
        assertEquals(0f, paletteStartFadeTarget(scrollValue = 0), 0f)
    }

    @Test
    fun startFade_isOnAsSoonAsRibbonIsScrolled() {
        assertEquals(1f, paletteStartFadeTarget(scrollValue = 1), 0f)
        assertEquals(1f, paletteStartFadeTarget(scrollValue = 120), 0f)
    }

    @Test
    fun endFade_isOffWhenRibbonFits() {
        // maxValue == 0 — переполнения нет, скрытых справа цветов нет.
        assertEquals(0f, paletteEndFadeTarget(scrollValue = 0, scrollMax = 0), 0f)
    }

    @Test
    fun endFade_isOnWhileHiddenColorsRemain() {
        assertEquals(1f, paletteEndFadeTarget(scrollValue = 0, scrollMax = 40), 0f)
        assertEquals(1f, paletteEndFadeTarget(scrollValue = 39, scrollMax = 40), 0f)
    }

    @Test
    fun endFade_isOffAtEndOfRibbon() {
        assertEquals(0f, paletteEndFadeTarget(scrollValue = 40, scrollMax = 40), 0f)
    }
}
