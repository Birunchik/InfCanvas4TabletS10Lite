package com.infinitecanvas.board.presentation.screen.board.huds

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
// локальный remember здесь разошёлся бы с ViewModel.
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
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSetBrushSize: (Float) -> Unit,
    onSelectColor: (Int) -> Unit,
    onSelectPresetIndex: (Int?) -> Unit,
    onRemovePresetColor: (Int) -> Unit,
    onUpdatePresetColor: (Int, Int) -> Unit,
    onPinColor: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateBack: () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Home,
                    contentDescription = stringResource(R.string.action_back_to_boards)
                )
            }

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
                contentDescription = stringResource(R.string.tool_eraser)
            )

            ToolIconToggle(
                checked = activeTool == CanvasTool.LASSO,
                onCheckedChange = onSelectLasso,
                iconRes = R.drawable.lasso_select,
                contentDescription = stringResource(R.string.tool_lasso)
            )

            IconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.action_undo)
                )
            }

            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = stringResource(R.string.action_redo)
                )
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
    val brushes: List<BrushSpec> = listOf(
        BrushSpec(BrushType.BALLPOINT, R.drawable.stylus_pen, R.string.brush_ballpoint),
        BrushSpec(BrushType.HIGHLIGHTER, R.drawable.stylus_highlighter, R.string.brush_highlighter)
    )

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        brushes.forEach { spec ->
            ToolIconToggle(
                checked = activeTool == CanvasTool.BRUSH && activeBrush.type == spec.type,
                onCheckedChange = { onSelectBrushType(spec.type) },
                iconRes = spec.iconRes,
                contentDescription = stringResource(spec.labelRes)
            )
        }
    }
}

private data class BrushSpec(
    val type: BrushType,
    val iconRes: Int,
    val labelRes: Int
)

@Composable
// Общий «тумблер-иконка» для всех инструментов: единый размер, скругление и
// фон выбранного состояния — чтобы кисти, ластик и лассо выглядели одинаково.
private fun ToolIconToggle(
    checked: Boolean,
    onCheckedChange: () -> Unit,
    iconRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    IconToggleButton(
        checked = checked,
        onCheckedChange = { onCheckedChange() },
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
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
}

@Composable
// Слайдер отдаёт сырые px; снап к кратным 4 и кламп 4..32 делает ViewModel (6.2),
// поэтому coerceIn здесь — только защита отображения.
private fun BrushSizeSlider(
    currentSize: Float,
    onSizeChanged: (Float) -> Unit
) {
    Column(
        modifier = Modifier.width(130.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.brush_size_format, currentSize.toInt()),
            style = MaterialTheme.typography.labelSmall
        )
        Slider(
            value = currentSize.coerceIn(4f, 32f),
            onValueChange = onSizeChanged,
            valueRange = 4f..32f,
            // steps=6 даёт 8 позиций с шагом 4 px — та же сетка, что у снапа в ViewModel.
            steps = 6,
            modifier = Modifier.height(32.dp)
        )
    }
}