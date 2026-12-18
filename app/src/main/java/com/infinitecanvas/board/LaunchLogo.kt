package com.infinitecanvas.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

private const val DrawingDuration = 940
private const val HoldDuration = 500
private const val FadeStart = DrawingDuration + HoldDuration
private const val FadeDuration = 180

@Composable
internal fun LaunchLogo(onFinished: () -> Unit) {
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val duration = FadeStart + FadeDuration
        time.animateTo(duration.toFloat(), tween(duration, easing = LinearEasing))
        onFinished()
    }
    Box(
        Modifier.fillMaxSize()
            .testTag("launch-logo")
            .graphicsLayer { alpha = 1f - ((time.value - FadeStart) / FadeDuration).coerceIn(0f, 1f) }
            .background(colorResource(R.color.launch_background))
            .pointerInput(Unit) { detectTapGestures { onFinished() } },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painterResource(R.drawable.launch_mark),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colorResource(R.color.launch_foreground)),
            modifier = Modifier.size(168.dp, 136.dp).revealStrokes { time.value }
        )
    }
}

// Маска открывает штрихи исходного вектора library_mark в его координатах 336 × 272.
private fun Modifier.revealStrokes(elapsed: () -> Float) = drawWithCache {
    val mask = Path()
    val sx = size.width / 336f
    val sy = size.height / 272f
    fun reveal(left: Float, top: Float, right: Float, bottom: Float) {
        if (right > left && bottom > top) {
            mask.addRect(Rect(left * sx, top * sy, right * sx, bottom * sy))
        }
    }
    onDrawWithContent {
        val t = elapsed()
        fun part(start: Int, end: Int) = ((t - start) / (end - start)).coerceIn(0f, 1f)
        mask.rewind()
        // ∑ от правого верхнего угла через обе диагонали к нижней перекладине.
        reveal(176 * (1 - part(0, 100)), 0f, 176f, 58f)
        reveal(0f, 58f, 176f, 58 + 156 * part(100, 280))
        reveal(0f, 214f, 176 * part(280, 380), 272f)
        // Единица, её основание и дробная черта.
        reveal(210f, 0f, 310f, 84 * part(380, 520))
        reveal(228f, 84f, 228 + 74 * part(520, 580), 110f)
        reveal(190f, 123f, 190 + 146 * part(580, 710), 149f)
        // n снизу вверх, по дуге и вниз.
        reveal(216f, 272 - 95 * part(710, 790), 249f, 272f)
        reveal(249f, 177f, 249 + 67 * part(790, 870), 226f)
        reveal(283f, 226f, 316f, 226 + 46 * part(870, DrawingDuration))
        clipPath(mask) { this@onDrawWithContent.drawContent() }
    }
}
