package com.infinitecanvas.board.presentation.screen.board.viewControllers

import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CanvasTool
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.round

// onClearSelectionRequested при смене инструмента обязателен: иначе выделение
// осталось бы активным и перехватывало бы жесты у лассо/ластика.
internal class BoardToolController(
    private val onClearSelectionRequested: () -> Unit,
    private val onSettingsChanged: () -> Unit
) {
    private val _activeTool = MutableStateFlow(CanvasTool.BRUSH)
    val activeTool: StateFlow<CanvasTool> = _activeTool.asStateFlow()

    private val _activeBrush = MutableStateFlow(
        Brush(
            type = BrushType.BALLPOINT,
            colorArgb = BoardSettings.DEFAULT_PALETTE[0],
            baseSize = BoardSettings.DEFAULT_BRUSH_SIZE,
            opacity = 1f
        )
    )
    val activeBrush: StateFlow<Brush> = _activeBrush.asStateFlow()

    private val _presetColors = MutableStateFlow(BoardSettings.DEFAULT_PALETTE.toList())
    val presetColors: StateFlow<List<Int>> = _presetColors.asStateFlow()

    private val _selectedPresetIndex = MutableStateFlow<Int?>(0)
    val selectedPresetIndex: StateFlow<Int?> = _selectedPresetIndex.asStateFlow()

    // opacity задаётся типом кисти (highlighter 0.4) — это единственное
    // место, где она меняется, не дублировать в UI.
    fun selectBrushType(type: BrushType) {
        _activeTool.value = CanvasTool.BRUSH
        _activeBrush.update { current ->
            val targetOpacity = when (type) {
                BrushType.HIGHLIGHTER -> 0.4f
                BrushType.BALLPOINT -> 1.0f
            }
            current.copy(
                type = type,
                opacity = targetOpacity
            )
        }
        onClearSelectionRequested()
    }

    fun selectEraser() {
        _activeTool.value = CanvasTool.ERASER
        onClearSelectionRequested()
    }

    fun selectLassoTool() {
        _activeTool.value = CanvasTool.LASSO
        onClearSelectionRequested()
    }

    fun selectColor(colorArgb: Int) {
        _activeBrush.update { it.copy(colorArgb = colorArgb) }
    }

    fun selectPresetIndex(index: Int?) {
        _selectedPresetIndex.value = index
    }

    // Загружает настройки доски: палитру и размер кисти. Выделенный пресет сбрасывается
    // на базовый (0) — id/индексы из прежней доски невалидны.
    fun setInitialSettings(settings: BoardSettings) {
        _presetColors.value = settings.palette.ifEmpty { BoardSettings.DEFAULT_PALETTE }.toList()
        _activeBrush.update { it.copy(baseSize = settings.brushSize) }
        _selectedPresetIndex.value = if (_presetColors.value.isNotEmpty()) 0 else null
    }

    /** Текущие настройки для сохранения вместе с доской. */
    fun currentSettings(): BoardSettings = BoardSettings(
        palette = _presetColors.value.toList(),
        brushSize = _activeBrush.value.baseSize
    )

    // Меняем и пресет, и активную кисть: в режиме редактирования пресета ожидается,
    // что текущий цвет сразу станет новым.
    fun updatePresetColorAt(index: Int, newColorArgb: Int) {
        _presetColors.update { current ->
            if (index in current.indices) {
                current.toMutableList().apply { set(index, newColorArgb) }
            } else {
                current
            }
        }
        _activeBrush.update { it.copy(colorArgb = newColorArgb) }
        onSettingsChanged()
    }

    // До 10 цветов (5.1). Базовый цвет (индекс 0) не вытесняется — он закреплён и
    // всегда остаётся в палитре; при переполнении вытесняется самый старый из
    // пользовательских (индекс 1).
    fun pinCurrentColor(colorArgb: Int) {
        _presetColors.update { current ->
            when {
                current.contains(colorArgb) -> current
                current.size < MAX_PRESET_COLORS -> current + colorArgb
                else -> listOf(current[0]) + current.drop(2) + colorArgb
            }
        }
        val newList = _presetColors.value
        _selectedPresetIndex.value = newList.indexOf(colorArgb).takeIf { it >= 0 }
        _activeBrush.update { it.copy(colorArgb = colorArgb) }
        onSettingsChanged()
    }

    // Последний цвет удалять нельзя: палитра без пресетов сломала бы выбор цвета.
    fun removePresetColor(index: Int) {
        val current = _presetColors.value
        if (current.size <= 1 || index !in current.indices) return
        val updated = current.toMutableList().apply { removeAt(index) }
        _presetColors.value = updated
        if (_selectedPresetIndex.value == index) {
            _selectedPresetIndex.value = null
        }
        onSettingsChanged()
    }

    // Слайдер HUD отдаёт непрерывные px, а рендер ждёт согласованный размер:
    // снап к шагу 4 и кламп 4..32 держат значения целыми (6.2).
    fun setSnappedBrushSize(rawSize: Float, step: Float = 4f) {
        val snapped = (round(rawSize / step) * step).coerceIn(MIN_BRUSH_SIZE, MAX_BRUSH_SIZE)
        _activeBrush.update { it.copy(baseSize = snapped) }
        onSettingsChanged()
    }

    private companion object {
        const val MAX_PRESET_COLORS = 10
        const val MIN_BRUSH_SIZE = 4f
        const val MAX_BRUSH_SIZE = 32f
    }
}
