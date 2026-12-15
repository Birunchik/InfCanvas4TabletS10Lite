package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition

private class SectionSnapshot<T>(var id: Any, var value: T)

@Composable
internal fun <T : Any> SectionTransition(
    id: Any,
    value: T,
    distance: Dp,
    modifier: Modifier,
    content: @Composable (T) -> Unit
) {
    val last = remember { SectionSnapshot(id, value) }
    var outgoing by remember(id) {
        mutableStateOf(if (last.id == id) null else SectionSnapshot(last.id, last.value))
    }
    SideEffect {
        last.id = id
        last.value = value
    }
    val progress = remember(id) { Animatable(if (outgoing == null) 1f else 0f) }
    LaunchedEffect(id) {
        progress.animateLibraryTransition(true, 300)
        outgoing = null
    }
    Box(modifier.clipToBounds()) {
        // Стабильный ключ сохраняет прокрутку уходящего раздела до конца перехода.
        val old = outgoing
        for (section in listOfNotNull(old?.id, id)) {
            key(section) {
                val exiting = section != id
                Box(
                    Modifier.graphicsLayer {
                        val t = progress.value
                        alpha = if (exiting) (1f - t * 1.6f).coerceAtLeast(0f) else t
                        translationY = distance.toPx() * (if (exiting) -t else 1f - t)
                    }.inactiveDuringExit(exiting)
                ) {
                    content(if (exiting) checkNotNull(old).value else value)
                }
            }
        }
    }
}
