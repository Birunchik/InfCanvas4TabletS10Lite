package com.infinitecanvas.board.presentation.screen.board.hud

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as ComposeBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.roundToInt
import com.infinitecanvas.feature.board.R

internal fun colorHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

@Composable
internal fun MiniatureColorPickerContent(
    initialColorInt: Int,
    canPin: Boolean,
    canDelete: Boolean,
    onColorChanged: (Int) -> Unit,
    onPinColor: (Int) -> Unit,
    onDeleteColor: () -> Unit
) {
    val initialHsv = remember {
        FloatArray(3).apply { AndroidColor.colorToHSV(initialColorInt, this) }
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }

    val hsvBuffer = remember { FloatArray(3) }
    val currentInt = remember(hue, saturation, value) {
        hsvBuffer[0] = hue
        hsvBuffer[1] = saturation
        hsvBuffer[2] = value
        AndroidColor.HSVToColor(hsvBuffer)
    }

    val hueGradientColors = remember {
        listOf(
            Color(AndroidColor.RED),
            Color(AndroidColor.YELLOW),
            Color(AndroidColor.GREEN),
            Color(AndroidColor.CYAN),
            Color(AndroidColor.BLUE),
            Color(AndroidColor.MAGENTA),
            Color(AndroidColor.RED)
        )
    }

    val saturationGradientColors = remember(hue, value) {
        listOf(
            Color(AndroidColor.HSVToColor(floatArrayOf(hue, 0f, value))),
            Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, value)))
        )
    }

    val valueGradientColors = remember(hue, saturation) {
        listOf(
            Color.Black,
            Color(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, 1f)))
        )
    }

    val preview = Color(currentInt)
    val colors = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.weight(1f)
                    .background(preview, RoundedCornerShape(8.dp))
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = colorHex(currentInt),
                    color = if (preview.luminance() > 0.18f) Color.Black else Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace
                )
            }
            IconButton(
                onClick = { if (canPin) onPinColor(currentInt) else onDeleteColor() },
                enabled = canPin || canDelete,
                modifier = Modifier.size(48.dp).background(
                    if (canPin) colors.primary else colors.surfaceContainerLow,
                    RoundedCornerShape(8.dp)
                )
            ) {
                Icon(
                    imageVector = if (canPin) Icons.Default.PushPin else Icons.Default.Delete,
                    contentDescription = stringResource(
                        if (canPin) R.string.action_pin_color else R.string.action_delete_color
                    ),
                    tint = if (canPin) colors.onPrimary else colors.error
                )
            }
        }

        HsvGradientSlider(
            label = stringResource(R.string.color_slider_hue),
            value = hue,
            valueRange = 0f..360f,
            gradientColors = hueGradientColors,
            onValueChange = { newHue ->
                hue = newHue
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(newHue, saturation, value)))
            }
        )

        HsvGradientSlider(
            label = stringResource(R.string.color_slider_saturation),
            value = saturation,
            valueRange = 0f..1f,
            gradientColors = saturationGradientColors,
            onValueChange = { newSat ->
                saturation = newSat
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(hue, newSat, value)))
            }
        )

        HsvGradientSlider(
            label = stringResource(R.string.color_slider_value),
            value = value,
            valueRange = 0f..1f,
            gradientColors = valueGradientColors,
            onValueChange = { newVal ->
                value = newVal
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, newVal)))
            }
        )
    }
}

@Composable
private fun HsvGradientSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    gradientColors: List<Color>,
    onValueChange: (Float) -> Unit
) {
    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start))
        .coerceIn(0f, 1f)
    val reading = if (valueRange.endInclusive == 360f) {
        "${value.roundToInt()}°"
    } else {
        "${(value * 100).roundToInt()}%"
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(reading, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val inset = 6.dp
        fun updateAt(x: Float, width: Int, padding: Float) {
            val position = ((x - padding) / (width - 2 * padding).coerceAtLeast(1f)).coerceIn(0f, 1f)
            onValueChange(valueRange.start + position * (valueRange.endInclusive - valueRange.start))
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(40.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                    setProgress { target ->
                        val next = target.coerceIn(valueRange)
                        if (next != value) onValueChange(next)
                        next != value
                    }
                }
                .pointerInput(valueRange) {
                    detectTapGestures { updateAt(it.x, size.width, inset.toPx()) }
                }
                .pointerInput(valueRange) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        updateAt(change.position.x, size.width, inset.toPx())
                    }
                }
        ) {
            val padding = inset.toPx()
            val x = padding + fraction * (size.width - 2 * padding)
            val track = 20.dp.toPx()
            drawRoundRect(
                brush = ComposeBrush.horizontalGradient(gradientColors, padding, size.width - padding),
                topLeft = Offset(0f, center.y - track / 2),
                size = Size(size.width, track),
                cornerRadius = CornerRadius(6.dp.toPx())
            )
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.55f),
                topLeft = Offset(x - padding, center.y - 15.dp.toPx()),
                size = Size(2 * padding, 30.dp.toPx()),
                cornerRadius = CornerRadius(padding)
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(x - 4.dp.toPx(), center.y - 13.dp.toPx()),
                size = Size(8.dp.toPx(), 26.dp.toPx()),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
        }
    }
}
