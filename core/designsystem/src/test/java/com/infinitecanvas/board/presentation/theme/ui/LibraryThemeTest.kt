package com.infinitecanvas.board.presentation.theme.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryThemeTest {
    @Test
    fun libraryAndSettingsShareNeutralSurfacesAndContrastingControls() {
        val light = libraryColorScheme(lightColorScheme())
        val dark = libraryColorScheme(darkColorScheme())
        assertEquals(Color.White, light.surface)
        assertEquals(Color(0xFF151515), dark.surface)
        assertEquals(Color(0xFF171717), light.onSurface)
        assertEquals(Color(0xFFF4F4F4), dark.onSurface)
        for (scheme in listOf(light, dark)) {
            assertEquals(scheme.onSurface, scheme.primary)
            assertEquals(scheme.surface, scheme.onPrimary)
        }
    }
}
