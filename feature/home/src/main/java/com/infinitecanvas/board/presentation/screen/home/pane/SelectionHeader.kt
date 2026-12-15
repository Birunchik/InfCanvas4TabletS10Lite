package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition

@Composable
internal fun SelectionHeader(
    selectionBar: (@Composable () -> Unit)?,
    modifier: Modifier,
    normal: @Composable RowScope.() -> Unit
) {
    val active = selectionBar != null
    val progress = remember { Animatable(if (active) 1f else 0f) }
    // Уходящая панель сохраняет последний счётчик до конца обратного перехода.
    var previous by remember { mutableStateOf(selectionBar) }
    if (selectionBar != null) SideEffect { previous = selectionBar }
    LaunchedEffect(active) {
        progress.animateLibraryTransition(active, 280)
        if (!active) previous = null
    }
    val showNormal by remember { derivedStateOf { progress.value < 1f } }
    Box(modifier.clipToBounds()) {
        if (!active || showNormal) {
            Row(
                Modifier.fillMaxSize().graphicsLayer { translationY = -size.height * progress.value }
                    .inactiveDuringExit(active),
                verticalAlignment = Alignment.CenterVertically,
                content = normal
            )
        }
        val actions = selectionBar ?: previous
        if (actions != null) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { translationY = size.height * (1f - progress.value) }
                    .inactiveDuringExit(!active),
                contentAlignment = Alignment.CenterStart
            ) {
                actions()
            }
        }
    }
}

internal fun Modifier.inactiveDuringExit(exiting: Boolean): Modifier =
    if (!exiting) this else clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
