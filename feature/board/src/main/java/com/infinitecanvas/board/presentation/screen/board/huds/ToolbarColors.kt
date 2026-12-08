package com.infinitecanvas.board.presentation.screen.board.huds

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// Доля surfaceBright в цвете панели: 1.0 сделала бы полосу почти белой в светлой теме,
// 0 — неотличимой от шапки.
private const val TOOLBAR_BRIGHTNESS = 0.6f

@Composable
internal fun toolbarContainerColor(): Color {
    val scheme = MaterialTheme.colorScheme
    // surfaceBright — самая яркая поверхность Material, и она светлее surfaceContainerHigh
    // (цвета шапки) и в светлой, и в тёмной теме. Соседние container-роли не подходят:
    // они идут «вверх» только в одной из тем (в светлой — surfaceContainer,
    // в тёмной — surfaceContainerHighest).
    return lerp(scheme.surfaceContainerHigh, scheme.surfaceBright, TOOLBAR_BRIGHTNESS)
}
