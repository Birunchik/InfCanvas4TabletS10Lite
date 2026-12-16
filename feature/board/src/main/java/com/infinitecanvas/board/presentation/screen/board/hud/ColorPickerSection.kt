package com.infinitecanvas.board.presentation.screen.board.hud

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.board.R

// Снимок нужен только на время перехода. Цвет не годится как ключ:
// два пресета могут совпасть после редактирования.
private class PaletteChange(val before: List<Int>, val deletedIndex: Int? = null) {
    val progress = Animatable(0f)
}

@Composable
internal fun ColorPickerSection(
    selectedPresetIndex: Int?,
    activeBrushColor: Int,
    presetColors: List<Int>,
    onSelectColor: (Int) -> Unit,
    onSelectPresetIndex: (Int?) -> Unit,
    onRemovePresetColor: (Int) -> Unit,
    onUpdatePresetColor: (Int, Int) -> Unit,
    onPinColor: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    // При совпадающих оттенках отмечаем только последний выбранный пресет.
    val checkedIndex = selectedPresetIndex?.takeIf { presetColors.getOrNull(it) == activeBrushColor }
        ?: presetColors.indexOf(activeBrushColor)

    // Нулевой пресет — закреплён: его нельзя ни удалить, ни перекрасить.
    val immutableIndex = 0

    // scrollState нужен, чтобы показать «размытие» на краях только при переполнении.
    val scrollState = rememberScrollState()
    var pending by remember { mutableStateOf<PaletteChange?>(null) }
    val change = pending?.takeIf { it.before != presetColors }
    val adding = change != null && change.deletedIndex == null
    // При заполненной палитре новый пресет вытесняет первый пользовательский.
    val removed = if (adding && change.before.size == presetColors.size) 1 else change?.deletedIndex
    val slots = if (removed == null) presetColors.size else presetColors.size + 1
    val swatchSize = 28.dp
    val gap = 6.dp
    val stride = swatchSize + gap
    val density = LocalDensity.current
    LaunchedEffect(change) {
        if (change == null) return@LaunchedEffect
        val scroll = if (adding) {
            launch {
                val width = with(density) { swatchSize.roundToPx() + stride.roundToPx() * presetColors.lastIndex }
                val end = (width - scrollState.viewportSize).coerceAtLeast(0)
                scrollState.animateScrollTo(end, tween(durationMillis = 240, delayMillis = 40))
            }
        } else null
        change.progress.animateTo(1f, tween(if (adding) 260 else 200))
        scroll?.join()
        pending = null
    }

    // Затухание краёв не появляется/исчезает скачком (например, когда лента только-только
    // переполнилась): анимируем альфу к цели, а сами градиенты рисуем всегда.
    val startFadeAlpha by animateFloatAsState(
        targetValue = paletteStartFadeTarget(scrollState.value),
        animationSpec = tween(durationMillis = 220),
        label = "paletteStartFade"
    )
    val endFadeAlpha by animateFloatAsState(
        targetValue = paletteEndFadeTarget(scrollState.value, scrollState.maxValue),
        animationSpec = tween(durationMillis = 220),
        label = "paletteEndFade"
    )

    Box(modifier) {
        Row(
            // "+" прижат вплотную к палитре (adjustment 1).
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Пресеты прокручиваются по горизонтали; кнопка "+" при этом остаётся на месте.
            // Ширина ограничена ~5 кружками (5.2); при меньшем числе цветов лента сжимается,
            // поэтому "+" всегда вплотную к последнему цвету (adjustment 1).
            Box(modifier = Modifier.weight(1f, fill = false).widthIn(max = 164.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(scrollState),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (slot in 0 until slots) {
                        val leaving = change != null && slot == removed
                        val index = if (removed != null && slot > removed) slot - 1 else slot
                        val colorInt = if (leaving) change.before[slot] else presetColors[index]
                        val entering = adding && !leaving && index == presetColors.lastIndex
                        val visibility = when {
                            leaving -> 1f - change.progress.value
                            entering -> change.progress.value
                            else -> 1f
                        }
                        val isSelected = !leaving && index == checkedIndex
                        val colorName = stringResource(R.string.color_slider_hue) + " " + colorHex(colorInt)
                        val isImmutable = index == immutableIndex
                        Box(
                            modifier = Modifier
                                .width(if (slot == 0) swatchSize else stride * visibility)
                                .padding(start = if (slot == 0) 0.dp else gap * visibility)
                                .requiredSize(swatchSize)
                                .graphicsLayer {
                                    alpha = visibility
                                    scaleX = visibility
                                    scaleY = visibility
                                }
                                .semantics {
                                    contentDescription = colorName
                                    selected = isSelected
                                }
                                .clip(CircleShape)
                                .background(Color(colorInt))
                                .clickable(enabled = !leaving) {
                                    // Закреплённый пресет не редактируется — его можно только выбрать кистью.
                                    if (isSelected && !isImmutable) {
                                        creating = false
                                        onSelectPresetIndex(index)
                                        menuExpanded = true
                                    } else {
                                        onSelectColor(colorInt)
                                        onSelectPresetIndex(index)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (!leaving) SwatchCheck(Color(colorInt), isSelected)
                        }
                    }
                }

                // «Размытие» только там, где реально есть скрытые цвета: слева — если
                // лента прокручена от начала, справа — если прокручена не до конца.
                // Когда цвет полностью виден (крайний), размытия нет (adjustment).
                // Высота фиксирована (28.dp = выбранный кружок): fillMaxHeight здесь
                // растянул бы ленту на всю высоту экрана (родитель — Row с unbounded height).
                // Фон панели инструментов, а не шапки: край ленты растворяется в нём.
                val fadeColor = MaterialTheme.colorScheme.surfaceContainerLow
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(18.dp)
                        .height(28.dp)
                        .graphicsLayer { alpha = startFadeAlpha }
                        .background(Brush.horizontalGradient(listOf(fadeColor, Color.Transparent)))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(18.dp)
                        .height(28.dp)
                        .graphicsLayer { alpha = endFadeAlpha }
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, fadeColor)))
                )
            }

            IconButton(
                onClick = {
                    creating = true
                    menuExpanded = true
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.action_open_palette),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(28.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                        .padding(4.dp)
                )
            }
        }

        BoardDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            val canDelete = !creating && selectedPresetIndex != null && selectedPresetIndex != immutableIndex

            MiniatureColorPickerContent(
                initialColorInt = activeBrushColor,
                canPin = creating,
                canDelete = canDelete,
                onColorChanged = { colorInt ->
                    if (creating) {
                        onSelectPresetIndex(null)
                        onSelectColor(colorInt)
                    } else if (canDelete) {
                        onUpdatePresetColor(selectedPresetIndex, colorInt)
                    }
                },
                onPinColor = { colorInt ->
                    if (creating) {
                        if (colorInt !in presetColors) pending = PaletteChange(presetColors)
                        onPinColor(colorInt)
                    }
                    menuExpanded = false
                },
                onDeleteColor = {
                    if (canDelete) {
                        pending = PaletteChange(presetColors, selectedPresetIndex)
                        onRemovePresetColor(selectedPresetIndex)
                        onSelectPresetIndex(null)
                    }
                    menuExpanded = false
                }
            )
        }
    }
}

internal fun swatchCheckInk(color: Color, surface: Color): Color {
    // Сохраняем белый штрих, пока его контраст с видимым фоном не ниже 3:1.
    val luminance = color.compositeOver(surface).luminance()
    return if (luminance > 0.30f) Color.Black else Color.White
}

@Composable
private fun SwatchCheck(color: Color, selected: Boolean) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(selected) {
        val target = if (selected) 1f else 0f
        if (progress.value != target) {
            progress.animateTo(target, tween(if (selected) 230 else 200))
        }
    }
    val visible by remember { derivedStateOf { progress.value > 0f } }
    if (!visible) return

    val ink = swatchCheckInk(color, MaterialTheme.colorScheme.surfaceContainerLow)
    Canvas(Modifier.size(15.dp)) {
        // Обе части идут под 45°, поэтому путь можно измерять по горизонтали.
        val unit = size.width / 18f
        val distance = progress.value * 14f
        val first = distance.coerceAtMost(5f)
        val width = 1.5.dp.toPx()
        if (first > 0f) {
            drawLine(
                ink, Offset(2f, 8f) * unit, Offset(2f + first, 8f + first) * unit,
                strokeWidth = width, cap = StrokeCap.Round
            )
        }
        if (distance > 5f) {
            drawLine(
                ink, Offset(7f, 13f) * unit, Offset(2f + distance, 18f - distance) * unit,
                strokeWidth = width, cap = StrokeCap.Round
            )
        }
    }
}

// Целевая альфа затухания края ленты. Слева — как только лента прокручена от начала,
// справа — только при переполнении и пока прокрутка не дошла до конца.
internal fun paletteStartFadeTarget(scrollValue: Int): Float =
    if (scrollValue > 0) 1f else 0f

internal fun paletteEndFadeTarget(scrollValue: Int, scrollMax: Int): Float =
    if (scrollMax > 0 && scrollValue < scrollMax) 1f else 0f
