package com.infinitecanvas.board.presentation.screen.board.hud

import android.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import com.infinitecanvas.feature.board.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SwatchMotionTest {
    @get:Rule
    val rule = createComposeRule(
        config = ComposeUiTestConfig(effectContext = object : MotionDurationScale {
            override val scaleFactor = 1f
        })
    )

    @Test
    fun previousCheckRetractsFromRightAndCanReverseMidStroke() {
        val colors = listOf(Color.BLACK, Color.BLUE)
        val selected = mutableStateOf(0)
        rule.setContent {
            ColorPickerSection(
                selectedPresetIndex = selected.value, activeBrushColor = colors[selected.value],
                presetColors = colors, onSelectColor = {}, onSelectPresetIndex = {},
                onRemovePresetColor = {}, onUpdatePresetColor = { _, _ -> }, onPinColor = {}
            )
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val black = rule.onNodeWithContentDescription(context.getString(R.string.color_slider_hue) + " #000000")
        fun rightEdge(): Int {
            val pixels = black.captureToImage().toPixelMap()
            // Проверяем только центр круга, исключая светлый фон за его краями.
            for (x in pixels.width * 4 / 5 downTo pixels.width / 5) {
                for (y in pixels.height / 4 until pixels.height * 3 / 4) {
                    if (pixels[x, y].red > 0.5f) return x
                }
            }
            return -1
        }

        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val full = rightEdge()
        selected.value = 1
        rule.mainClock.advanceTimeBy(128)
        val partial = rightEdge()
        assertTrue("partial=$partial, full=$full", partial in 1 until full)
        selected.value = 0
        rule.mainClock.advanceTimeBy(320)
        assertEquals(full, rightEdge())
        selected.value = 1
        rule.mainClock.advanceTimeBy(320)
        assertEquals(-1, rightEdge())
    }
}
