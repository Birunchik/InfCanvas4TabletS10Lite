package com.infinitecanvas.board.presentation.screen.board.huds

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.infinitecanvas.feature.board.R

@Composable
internal fun ColorPickerSection(
    selectedPresetIndex: Int?,
    activeBrushColor: Int,
    presetColors: List<Int>,
    onSelectColor: (Int) -> Unit,
    onSelectPresetIndex: (Int?) -> Unit,
    onRemovePresetColor: (Int) -> Unit,
    onUpdatePresetColor: (Int, Int) -> Unit,
    onPinColor: (Int) -> Unit
) {
    // selectedPresetIndex — это ещё и режим редактирования: клик по уже выбранному
    // цвету открывает палитру, и правки пишутся в пресет, а не в кисть.
    var menuExpanded by remember { mutableStateOf(false) }

    // Высота Row-якоря в пикселях — нужна, чтобы открыть Popup ровно под ним.
    // Снимаем через onGloballyPositioned, а не хардкодим, чтобы не сломаться
    // при смене размера IconButton / темы.
    var anchorHeightPx by remember { mutableIntStateOf(0) }

    // Нулевой пресет — закреплён: его нельзя ни удалить, ни перекрасить.
    val immutableIndex = 0

    // scrollState нужен, чтобы показать «размытие» на краях только при переполнении.
    val scrollState = rememberScrollState()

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

    Box {
        Row(
            modifier = Modifier.onGloballyPositioned { anchorHeightPx = it.size.height },
            // "+" прижат вплотную к палитре (adjustment 1).
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Пресеты прокручиваются по горизонтали; кнопка "+" при этом остаётся на месте.
            // Ширина ограничена ~5 кружками (5.2); при меньшем числе цветов лента сжимается,
            // поэтому "+" всегда вплотную к последнему цвету (adjustment 1).
            Box(modifier = Modifier.widthIn(max = 164.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    presetColors.forEachIndexed { index, colorInt ->
                        val isSelected = activeBrushColor == colorInt
                        val isImmutable = index == immutableIndex
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 28.dp else 24.dp)
                                .clip(CircleShape)
                                .background(Color(colorInt))
                                .clickable {
                                    // Закреплённый пресет не редактируется — его можно только выбрать кистью.
                                    if (isSelected && !isImmutable) {
                                        onSelectPresetIndex(index)
                                        menuExpanded = true
                                    } else {
                                        onSelectColor(colorInt)
                                        onSelectPresetIndex(index)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            // Вместо обводки — галочка контрастного цвета к фону кружка.
                            if (isSelected) {
                                val tint = if (Color(colorInt).luminance() > 0.5f) {
                                    Color.Black
                                } else {
                                    Color.White
                                }
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // «Размытие» только там, где реально есть скрытые цвета: слева — если
                // лента прокручена от начала, справа — если прокручена не до конца.
                // Когда цвет полностью виден (крайний), размытия нет (adjustment).
                // Высота фиксирована (28.dp = выбранный кружок): fillMaxHeight здесь
                // растянул бы ленту на всю высоту экрана (родитель — Row с unbounded height).
                // Фон панели инструментов, а не шапки: край ленты растворяется в нём.
                val fadeColor = toolbarContainerColor()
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
                    onSelectPresetIndex(null)
                    menuExpanded = true
                },
                modifier = Modifier.size(36.dp)
            ) {
                // Прозрачный кружок с обводкой — без заливки текущим цветом кисти.
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.action_open_palette),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (menuExpanded) {
            Popup(
                onDismissRequest = { menuExpanded = false },
                // focusable + dismissOnClickOutside/BackPress = поведение DropdownMenu:
                // клик снаружи или системный back закрывают меню.
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                ),
                // TopStart выравнивает Popup по верхнему-левому углу Box (то есть по Row).
                alignment = Alignment.TopStart,
                offset = IntOffset(
                    x = 0,
                    y = anchorHeightPx
                )
            ) {
                // Surface заменяет внутренний контейнер DropdownMenu: скругление,
                // тень, surface — но без встроенного DropdownMenuVerticalPadding (8dp).
                Surface(
                    modifier = Modifier.width(276.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 2.dp,
                    tonalElevation = 0.dp
                ) {
                    val isImmutablePreset = selectedPresetIndex == immutableIndex

                    // Пиннить можно только новый цвет; удалять — только существующий,
                    // не последний и не закреплённый. Кнопки именно неактивны, а не
                    // скрыты, чтобы меню не меняло высоту.
                    val canPin = selectedPresetIndex == null
                    val canDelete = !isImmutablePreset && selectedPresetIndex != null

                    MiniatureColorPickerContent(
                        initialColorInt = activeBrushColor,
                        canPin = canPin,
                        canDelete = canDelete,
                        onColorChanged = { colorInt ->
                            when {
                                isImmutablePreset -> Unit
                                selectedPresetIndex != null -> onUpdatePresetColor(selectedPresetIndex, colorInt)
                                else -> onSelectColor(colorInt)
                            }
                        },
                        onPinColor = { colorInt ->
                            if (canPin) {
                                onPinColor(colorInt)
                            }
                            menuExpanded = false
                        },
                        onDeleteColor = {
                            if (canDelete) {
                                onRemovePresetColor(selectedPresetIndex)
                                onSelectPresetIndex(null)
                            }
                            menuExpanded = false
                        }
                    )
                }
            }
        }
    }
}

// Целевая альфа затухания края ленты. Слева — как только лента прокручена от начала,
// справа — только при переполнении и пока прокрутка не дошла до конца.
internal fun paletteStartFadeTarget(scrollValue: Int): Float =
    if (scrollValue > 0) 1f else 0f

internal fun paletteEndFadeTarget(scrollValue: Int, scrollMax: Int): Float =
    if (scrollMax > 0 && scrollValue < scrollMax) 1f else 0f
