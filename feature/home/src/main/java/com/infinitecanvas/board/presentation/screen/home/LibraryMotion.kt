package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

private object LibraryMotionScale : MotionDurationScale {
    override val scaleFactor = 1f
}

// Анимации библиотеки работают и при выключенных системных анимациях.
internal suspend fun Animatable<Float, AnimationVector1D>.animateLibraryTransition(active: Boolean, duration: Int) {
    val target = if (active) 1f else 0f
    if (value == target) return
    withLibraryMotion { animateTo(target, tween(duration)) }
}

internal suspend fun withLibraryMotion(block: suspend () -> Unit) {
    if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
        withContext(LibraryMotionScale) { block() }
    } else block()
}
