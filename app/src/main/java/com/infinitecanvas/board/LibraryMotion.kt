package com.infinitecanvas.board

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

internal const val BoardDuration = 380

// Масштабируем готовый холст, чтобы не менять размер рабочей области на каждом кадре.
@Composable
internal fun SharedTransitionScope.boardBounds(
    id: Long,
    visibility: AnimatedVisibilityScope,
    isPreview: Boolean
): Modifier =
    Modifier.sharedBounds(
        sharedContentState = rememberSharedContentState(key = id),
        animatedVisibilityScope = visibility,
        boundsTransform = { _, _ -> tween(BoardDuration) },
        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop),
        // При открытии сразу показываем один холст. Плавную смену слоёв оставляем для возврата.
        enter = if (isPreview) fadeIn(tween(190, delayMillis = 70)) else EnterTransition.None,
        exit = if (isPreview) fadeOut(snap()) else fadeOut(tween(190, delayMillis = 110))
    )

internal val settingsEnter = slideInHorizontally(tween(320)) { it / 6 } + fadeIn(tween(250))
internal val settingsExit = slideOutHorizontally(tween(260)) { it / 6 } + fadeOut(tween(230))
