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
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.abs
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.VerticalDivider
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
    BoardPanelSurface(BoardPanel.Tools, modifier) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
                ) {
                    val spacing = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    Row(
                        horizontalArrangement = spacing,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        ToolGroup(activeTool, activeBrush.type) {
                            BrushSelector(
                                activeTool = activeTool,
                                activeBrush = activeBrush,
                                onSelectBrushType = onSelectBrushType
                            )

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
                                    LassoMenu(lassoMode, addToSelection, onAddChange, onModeChange, dismiss)
                                }
                            )
                        }

                        ToolbarDivider()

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

                    Row(
                        modifier = Modifier.widthIn(max = 376.dp),
                        horizontalArrangement = spacing,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ColorPickerSection(
                            modifier = Modifier.weight(1f, fill = false),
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
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun ToolbarDivider() {
    VerticalDivider(
        modifier = Modifier.height(32.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

private val ToolSize = 40.dp
private val ToolGap = 6.dp
private val ToolShape = RoundedCornerShape(12.dp)

@Composable
private fun ToolGroup(
    activeTool: CanvasTool,
    brushType: BrushType,
    content: @Composable () -> Unit
) {
    val index = when (activeTool) {
        CanvasTool.BRUSH -> BRUSH_SPECS.indexOfFirst { it.type == brushType }
        CanvasTool.ERASER -> BRUSH_SPECS.size
        CanvasTool.LASSO -> BRUSH_SPECS.size + 1
    }
    val position by animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = spring(dampingRatio = 1f, stiffness = 520f),
        label = "toolHighlight"
    )
    Box {
        Spacer(
            Modifier.offset {
                // Row округляет размер кнопки и промежуток по отдельности.
                val step = ToolSize.roundToPx() + ToolGap.roundToPx()
                IntOffset((position * step).roundToInt(), 0)
            }.size(ToolSize)
                .background(MaterialTheme.colorScheme.secondaryContainer, ToolShape)
                .testTag("toolHighlight")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(ToolGap)) { content() }
    }
}

@Composable
private fun BrushSelector(
    activeTool: CanvasTool,
    activeBrush: Brush,
    onSelectBrushType: (BrushType) -> Unit
) {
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
    onSelect: (LassoMode) -> Unit,
    dismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val position = remember { Animatable(selected.ordinal.toFloat()) }
    val reveal = remember { Animatable(0f) }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(180)) }
    LaunchedEffect(selected) {
        val target = selected.ordinal.toFloat()
        if (position.value != target) {
            position.animateTo(target, tween(210))
            dismiss()
        }
    }

    Column(Modifier.graphicsLayer {
        alpha = reveal.value
        translationY = (1f - reveal.value) * -6.dp.toPx()
    }) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                .background(colors.surfaceContainerLow, RoundedCornerShape(10.dp))
                .padding(horizontal = 2.dp, vertical = 4.dp)
        ) {
            Spacer(
                Modifier.fillMaxWidth(1f / LassoMode.entries.size).height(48.dp)
                    .graphicsLayer { translationX = direction * size.width * position.value }
                    .padding(horizontal = 2.dp)
                    .background(colors.primary, RoundedCornerShape(8.dp))
                    .testTag("lassoHighlight")
            )
            Row(Modifier.fillMaxWidth()) {
                LassoMode.entries.forEach { mode ->
                    val label = when (mode) {
                        LassoMode.FREEHAND -> R.string.lasso_freehand
                        LassoMode.RECTANGLE -> R.string.lasso_rectangle
                        LassoMode.SCREENSHOT -> R.string.lasso_screenshot
                    }
                    val active = selected == mode
                    val distance = abs(position.value - mode.ordinal)
                    Box(
                        modifier = Modifier.weight(1f).height(48.dp)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .selectable(active, role = Role.RadioButton) {
                                if (active) dismiss() else onSelect(mode)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(mode.icon),
                            contentDescription = stringResource(label),
                            tint = lerp(colors.onPrimary, colors.onSurfaceVariant, distance.coerceIn(0f, 1f))
                        )
                    }
                }
            }
        }
        val enabled = selected != LassoMode.SCREENSHOT
        val labelColor by animateColorAsState(
            if (enabled) colors.onSurface else colors.onSurfaceVariant,
            tween(180), label = "lassoAdditiveLabel"
        )
        Row(
            Modifier.fillMaxWidth()
                .toggleable(additive, enabled, role = Role.Switch, onValueChange = onAddChange)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.lasso_menu_additive), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = labelColor)
            Switch(checked = additive, enabled = enabled, onCheckedChange = null)
        }
    }
}

@Composable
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

    val colors = MaterialTheme.colorScheme
    val selection by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(if (checked) 190 else 140),
        label = "toolSelection"
    )

    // Box — якорь DropdownMenu: меню раскрывается под кнопкой инструмента.
    Box {
        IconToggleButton(
            checked = checked,
            onCheckedChange = {
                if (checked) menuExpanded = true else onCheckedChange()
            },
            modifier = modifier.size(ToolSize).clip(ToolShape)
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = contentDescription,
                tint = lerp(colors.onSurfaceVariant, colors.onSecondaryContainer, selection),
                modifier = Modifier.graphicsLayer {
                    scaleX = 0.94f + 0.06f * selection
                    scaleY = scaleX
                }
            )
        }

        BoardDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(iconRes), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                }
                Text(
                    stringResource(menuTitleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (customMenu != null) {
                customMenu { menuExpanded = false }
            } else {
                ToolMenuItems(menuItemRes) { menuExpanded = false }
            }
        }
    }
}

@Composable
private fun ToolMenuItems(items: List<Int>, onItemClick: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        items.forEachIndexed { index, res ->
            val icon = when (res) {
                R.string.brush_menu_tilt -> Icons.AutoMirrored.Filled.RotateRight
                R.string.brush_menu_opacity -> Icons.Default.Opacity
                R.string.eraser_menu_size -> Icons.Default.Straighten
                R.string.eraser_menu_scribble -> Icons.Default.Gesture
                else -> Icons.Default.LineWeight
            }
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp))
            DropdownMenuItem(
                text = { Text(stringResource(res), style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                onClick = onItemClick
            )
        }
    }
}

@Composable
private fun BrushSizeSlider(
    currentSize: Float,
    onSizeChanged: (Float) -> Unit
) {
    val size = currentSize.coerceIn(4f, 32f)
    val fraction = (size - 4f) / 28f
    val visualFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(dampingRatio = 1f, stiffness = 950f),
        label = "brushSize"
    )
    var trackWidth by remember { mutableIntStateOf(0) }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val label = stringResource(R.string.brush_menu_width)
    val reading = stringResource(R.string.brush_size_format, size.toInt())
    val colors = MaterialTheme.colorScheme
    val state = rememberSliderState(size, 6, 4f..32f)
    SideEffect { state.value = size }

    Row(Modifier.width(156.dp), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            state = state,
            onValueChange = onSizeChanged,
            modifier = Modifier.weight(1f).height(40.dp).semantics {
                contentDescription = label
                stateDescription = reading
            },
            thumb = {
                Box(
                    Modifier.size(22.dp)
                        // Material сразу выбирает шаг. Сдвигаем только изображение бегунка.
                        .graphicsLayer {
                            translationX = (visualFraction - fraction) * trackWidth * direction
                        }
                        .shadow(2.dp, CircleShape)
                        .background(colors.surface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(14.dp).graphicsLayer {
                            scaleX = (5f + 9f * visualFraction) / 14f
                            scaleY = scaleX
                        }.background(colors.primary, CircleShape)
                    )
                }
            },
            track = {
                BrushWidthTrack(Modifier.onSizeChanged { trackWidth = it.width }) { visualFraction }
            }
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = reading,
            modifier = Modifier.widthIn(min = 50.dp)
                .background(colors.secondaryContainer, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            color = colors.onSecondaryContainer,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun BrushWidthTrack(modifier: Modifier, fraction: () -> Float) {
    val colors = MaterialTheme.colorScheme
    Spacer(
        modifier.fillMaxWidth().height(8.dp).drawWithCache {
            val rtl = layoutDirection == LayoutDirection.Rtl
            val start = if (rtl) size.width else 0f
            val end = size.width - start
            val direction = if (rtl) -1f else 1f
            val tip = 1.dp.toPx()
            val radius = size.height / 2
            val stroke = Path().apply {
                moveTo(start + direction * tip, radius - tip)
                lineTo(end - direction * radius, 0f)
                cubicTo(end, 0f, end, size.height, end - direction * radius, size.height)
                lineTo(start + direction * tip, radius + tip)
                cubicTo(start, radius + tip, start, radius - tip, start + direction * tip, radius - tip)
                close()
            }
            onDrawBehind {
                drawPath(stroke, colors.outlineVariant)
                val x = start + (end - start) * fraction()
                clipRect(left = minOf(start, x), right = maxOf(start, x)) {
                    drawPath(stroke, colors.primary)
                }
            }
        }
    )
}
