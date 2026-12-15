package com.infinitecanvas.board.presentation.screen.board.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.feature.board.R

@Composable
// Панель stateless: инструмент и цвет приходят из StateFlow, действия — колбэками;
// локальный remember здесь разошёлся бы с ViewModel. Исключение — открытое меню
// инструмента: это эфемерное UI-состояние, которого нет в модели экрана.
internal fun BoardTopBar(
    activeTool: CanvasTool,
    activeBrush: Brush,
    canUndo: Boolean,
    canRedo: Boolean,
    presetColors: List<Int>,
    selectedPresetIndex: Int?,
    onSelectBrushType: (BrushType) -> Unit,
    onSelectEraser: () -> Unit,
    onSelectLasso: () -> Unit,
    lassoMode: LassoMode,
    addToSelection: Boolean,
    onModeChange: (LassoMode) -> Unit,
    onAddChange: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSetBrushSize: (Float) -> Unit,
    onSelectColor: (Int) -> Unit,
    onSelectPresetIndex: (Int?) -> Unit,
    onRemovePresetColor: (Int) -> Unit,
    onUpdatePresetColor: (Int, Int) -> Unit,
    onPinColor: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        // Полоса прижата к шапке: без скруглений, на всю ширину и чуть светлее её.
        color = toolbarContainerColor(),
        tonalElevation = 3.dp
    ) {
        // Меньший минимум интерактивных элементов (40 вместо 48) — панель ниже,
        // при этом кнопки остаются крупными для пера и пальца.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrushSelector(
                    activeTool = activeTool,
                    activeBrush = activeBrush,
                    onSelectBrushType = onSelectBrushType
                )

                ToolbarDivider()

                ColorPickerSection(
                    selectedPresetIndex = selectedPresetIndex,
                    activeBrushColor = activeBrush.colorArgb,
                    presetColors = presetColors,
                    onSelectColor = onSelectColor,
                    onSelectPresetIndex = onSelectPresetIndex,
                    onRemovePresetColor = onRemovePresetColor,
                    onUpdatePresetColor = onUpdatePresetColor,
                    onPinColor = onPinColor
                )

                ToolbarDivider()

                BrushSizeSlider(
                    currentSize = activeBrush.baseSize,
                    onSizeChanged = onSetBrushSize
                )

                ToolbarDivider()

                ToolIconToggle(
                    checked = activeTool == CanvasTool.ERASER,
                    onCheckedChange = onSelectEraser,
                    iconRes = R.drawable.ink_eraser,
                    contentDescription = stringResource(R.string.tool_eraser),
                    menuTitleRes = R.string.tool_eraser,
                    menuItemRes = ERASER_MENU_ITEMS
                )

                ToolIconToggle(
                    checked = activeTool == CanvasTool.LASSO,
                    onCheckedChange = onSelectLasso,
                    iconRes = lassoMode.icon,
                    contentDescription = stringResource(R.string.tool_lasso),
                    menuTitleRes = R.string.tool_lasso,
                    customMenu = { dismiss ->
                        LassoMenu(lassoMode, addToSelection, onAddChange) {
                            onModeChange(it)
                            dismiss()
                        }
                    }
                )

                IconButton(onClick = onUndo, enabled = canUndo) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.action_undo)
                    )
                }

                IconButton(onClick = onRedo, enabled = canRedo) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.action_redo)
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarDivider() {
    HorizontalDivider(
        modifier = Modifier
            .width(1.dp)
            .height(32.dp),
        thickness = DividerDefaults.Thickness,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
// Подсветка чипа требует одновременно BRUSH и совпадения типа: при ERASER/LASSO
// Brush.type сохраняется, но выбранным не должен выглядеть ни один чип.
private fun BrushSelector(
    activeTool: CanvasTool,
    activeBrush: Brush,
    onSelectBrushType: (BrushType) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        BRUSH_SPECS.forEach { spec ->
            ToolIconToggle(
                checked = activeTool == CanvasTool.BRUSH && activeBrush.type == spec.type,
                onCheckedChange = { onSelectBrushType(spec.type) },
                iconRes = spec.iconRes,
                contentDescription = stringResource(spec.labelRes),
                menuTitleRes = spec.labelRes,
                menuItemRes = spec.menuItemRes
            )
        }
    }
}

private data class BrushSpec(
    val type: BrushType,
    val iconRes: Int,
    val labelRes: Int,
    val menuItemRes: List<Int>
)

// Пункты меню инструментов пока без функционала: меню открывается, а действия
// (толщина, прозрачность, режимы ластика) подключим отдельной задачей.
private val BRUSH_SPECS = listOf(
    BrushSpec(
        type = BrushType.BALLPOINT,
        iconRes = R.drawable.stylus_pen,
        labelRes = R.string.brush_ballpoint,
        menuItemRes = listOf(R.string.brush_menu_width, R.string.brush_menu_tilt)
    ),
    BrushSpec(
        type = BrushType.HIGHLIGHTER,
        iconRes = R.drawable.stylus_highlighter,
        labelRes = R.string.brush_highlighter,
        menuItemRes = listOf(R.string.brush_menu_width, R.string.brush_menu_opacity)
    )
)

private val ERASER_MENU_ITEMS = listOf(
    R.string.eraser_menu_size,
    R.string.eraser_menu_scribble
)

private val LassoMode.icon: Int
    get() = when (this) {
        LassoMode.FREEHAND -> R.drawable.lasso_select
        LassoMode.RECTANGLE -> R.drawable.lasso_rectangle
        LassoMode.SCREENSHOT -> R.drawable.lasso_screenshot
    }

@Composable
private fun LassoMenu(
    selected: LassoMode,
    additive: Boolean,
    onAddChange: (Boolean) -> Unit,
    onSelect: (LassoMode) -> Unit
) {
    Row(
        Modifier.width(272.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        LassoMode.entries.forEach { mode ->
            val label = when (mode) {
                LassoMode.FREEHAND -> R.string.lasso_freehand
                LassoMode.RECTANGLE -> R.string.lasso_rectangle
                LassoMode.SCREENSHOT -> R.string.lasso_screenshot
            }
            FilledIconToggleButton(
                checked = selected == mode,
                onCheckedChange = { onSelect(mode) },
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(painterResource(mode.icon), contentDescription = stringResource(label))
            }
        }
    }
    HorizontalDivider()
    val enabled = selected != LassoMode.SCREENSHOT
    Row(
        Modifier.fillMaxWidth()
            .toggleable(additive, enabled, role = Role.Switch, onValueChange = onAddChange)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.lasso_menu_additive), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge)
        Switch(checked = additive, enabled = enabled, onCheckedChange = null)
    }
}

@Composable
// Общий «тумблер-иконка» для всех инструментов: единый размер, скругление и
// фон выбранного состояния — чтобы кисти, ластик и лассо выглядели одинаково.
// Нажатие на уже выбранный инструмент открывает его меню, а не переключает его повторно.
private fun ToolIconToggle(
    checked: Boolean,
    onCheckedChange: () -> Unit,
    iconRes: Int,
    contentDescription: String,
    menuTitleRes: Int,
    menuItemRes: List<Int> = emptyList(),
    customMenu: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    // Box — якорь DropdownMenu: меню раскрывается под кнопкой инструмента.
    Box {
        IconToggleButton(
            checked = checked,
            onCheckedChange = {
                if (!checked) onCheckedChange()
                if (checked || customMenu != null) menuExpanded = true
            },
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (checked) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent
                )
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = contentDescription,
                tint = if (checked) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            if (customMenu != null) customMenu { menuExpanded = false }
            else ToolMenuContent(
                titleRes = menuTitleRes,
                itemRes = menuItemRes,
                onItemClick = { menuExpanded = false }
            )
        }
    }
}

@Composable
// Меню инструмента: заголовок с именем инструмента и его настройки.
// Пункты пока не выполняют действий — это заготовка под будущие настройки.
private fun ToolMenuContent(
    titleRes: Int,
    itemRes: List<Int>,
    onItemClick: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleSmall
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    itemRes.forEach { res ->
        DropdownMenuItem(
            text = { Text(stringResource(res)) },
            onClick = onItemClick
        )
    }
}

@Composable
// Слайдер отдаёт сырые px; снап к кратным 4 и кламп 4..32 делает ViewModel (6.2),
// поэтому coerceIn здесь — только защита отображения. Значение показываем сбоку (5).
private fun BrushSizeSlider(
    currentSize: Float,
    onSizeChanged: (Float) -> Unit
) {
    Row(
        modifier = Modifier.width(150.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Slider(
            value = currentSize.coerceIn(4f, 32f),
            onValueChange = onSizeChanged,
            valueRange = 4f..32f,
            // steps=6 даёт 8 позиций с шагом 4 px — та же сетка, что у снапа в ViewModel.
            steps = 6,
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.brush_size_format, currentSize.toInt()),
            style = MaterialTheme.typography.labelSmall
        )
    }
}
