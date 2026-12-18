package com.infinitecanvas.board

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private val launchConfig = ComposeUiTestConfig(effectContext = object : MotionDurationScale {
    override val scaleFactor = 1f
})

class LaunchLifecycleTest {
    @get:Rule
    val rule = createEmptyComposeRule(config = launchConfig)

    @Test
    fun introOnlyAppearsOnFreshLaunch() {
        rule.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val logo = rule.onNodeWithTag("launch-logo")
            rule.mainClock.advanceTimeBy(160)
            logo.assertExists()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            rule.mainClock.advanceTimeBy(160)
            logo.assertDoesNotExist()
            scenario.recreate()
            rule.mainClock.advanceTimeBy(160)
            logo.assertDoesNotExist()
        }
    }
}

class LaunchLogoTest {
    @get:Rule
    val rule = createComposeRule(config = launchConfig)

    @Test
    fun lightIntro() = checkIntro(Configuration.UI_MODE_NIGHT_NO, Color(0xFF171717), Color.White)

    @Test
    fun darkIntro() = checkIntro(Configuration.UI_MODE_NIGHT_YES, Color.White, Color(0xFF171717))

    private fun checkIntro(nightMode: Int, foreground: Color, background: Color) {
        var finishes = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val base = LocalContext.current
            val context = remember(base) {
                base.createConfigurationContext(Configuration().apply { uiMode = nightMode })
            }
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides context.resources.configuration
            ) {
                Box(Modifier.background(Color.Blue)) {
                    LaunchLogo { finishes++ }
                }
            }
        }
        fun checkFrame(delta: Long, expected: String) {
            rule.mainClock.advanceTimeBy(delta)
            val frame = rule.onRoot().captureToImage().toPixelMap()
            val scale = rule.density.density * 0.5f
            fun ink(x: Int, y: Int): Char {
                val color = frame[frame.width / 2 + ((x - 168) * scale).toInt(),
                    frame.height / 2 + ((y - 136) * scale).toInt()]
                return when (color) {
                    foreground -> '+'
                    background -> '-'
                    else -> error("Unexpected color at ($x, $y): $color")
                }
            }
            // Верх и низ суммы, единица, черта, левая стойка n.
            val pixels = listOf(ink(140, 38), ink(140, 234), ink(265, 50), ink(260, 136), ink(230, 240))
            assertEquals(expected, pixels.joinToString(""))
        }
        checkFrame(160, "+----")
        checkFrame(240, "++---")
        checkFrame(176, "+++--")
        checkFrame(144, "++++-")
        checkFrame(240, "+++++")
        checkFrame(448, "+++++")
        rule.runOnIdle { assertEquals(0, finishes) }
        rule.mainClock.advanceTimeBy(320)
        rule.runOnIdle { assertEquals(1, finishes) }
    }
}
