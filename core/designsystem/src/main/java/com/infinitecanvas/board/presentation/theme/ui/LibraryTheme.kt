package com.infinitecanvas.board.presentation.theme.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Composable
fun LibraryTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = libraryColorScheme(MaterialTheme.colorScheme), content = content)
}

internal fun libraryColorScheme(base: ColorScheme): ColorScheme {
    val dark = base.surface.luminance() < 0.5f
    val paper = if (dark) Color(0xFF151515) else Color.White
    val ink = if (dark) Color(0xFFF4F4F4) else Color(0xFF171717)
    val muted = if (dark) Color(0xFFBDBDBD) else Color(0xFF616161)
    val rail = if (dark) Color(0xFF202020) else Color(0xFFF6F6F6)
    val highlight = if (dark) Color(0xFF383838) else Color(0xFFE6E6E6)
    val divider = if (dark) Color(0xFF444444) else Color(0xFFDDDDDD)
    return base.copy(
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceContainerLowest = paper, surfaceContainerLow = rail, surfaceContainer = rail,
        surfaceContainerHigh = rail, surfaceContainerHighest = highlight, surfaceTint = Color.Transparent,
        surfaceVariant = highlight, onSurfaceVariant = muted, outline = muted, outlineVariant = divider,
        primary = ink, onPrimary = paper, primaryContainer = highlight, onPrimaryContainer = ink,
        secondary = ink, onSecondary = paper, secondaryContainer = highlight, onSecondaryContainer = ink,
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper
    )
}
