package com.infinitecanvas.board.presentation.screen.settings

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.feature.settings.R
import org.junit.Rule
import org.junit.Test

class SettingsRouteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun rowsReflectSavedValuesAndToggleIndependently() {
        val store = FakeAppSettingsStore(AppSettings(scribbleEraseEnabled = false))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent { InfCanvasTheme { SettingsRoute(store) {} } }

        val scribble = compose.onNodeWithText(context.getString(R.string.settings_scribble_erase))
        val air = compose.onNodeWithText(context.getString(R.string.settings_air_select_delete))
        scribble.performScrollTo().assertIsOff().performClick().assertIsOn()
        air.performScrollTo().assertIsOn().performClick().assertIsOff()
        scribble.assertIsOn()
    }
}
