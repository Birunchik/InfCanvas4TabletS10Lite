package com.infinitecanvas.board.presentation.canvas.raster

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState

/**
 * «Грациозное отпускание» перетаскивания выделения.
 *
 * Зачем: когда `BoardRasterCache.canRasterize` включает LOD-растр (масштаб, при котором
 * весь контент ещё влезает в разумное разрешение), доска рисуется растром
 * (`BoardRasterCache`). После коммита перемещения набор штрихов меняется, и
 * `BoardRasterCache.rasterFor` честно отдаёт `null` (защита от «призрака» на старом
 * месте). До готовности нового растра кадр рисуется **вектором**, а векторный путь
 * применяет `adaptiveMinScreenSizePx` — суб-пиксельные штрихи отбрасываются. Растр их
 * показывал, вектор — нет: на отпускании штрихи «мелькают» (видно только при отдалении,
 * где вообще используется растр).
 *
 * Решение: в момент коммита запоминаем последний кадр драга — фон «всё кроме выделения»
 * и растр самого выделения со сдвигом. При чистом перемещении выделения фон **инвариантен**
 * (выделенные штрихи в него не входят, см. [visibleStrokesFor]), а выделение сдвигается на
 * ровно тот же вектор, что уходит в модель. Значит снимок уже содержит целевое изображение,
 * и пока новый LOD-растр не готов, показываем его вместо вектора с миганием.
 *
 * Снимок живёт до одного из событий: готов новый LOD-растр, изменился вьюпорт/размер
 * холста/набор выделения/список штрихов, начался новый драг.
 */
internal class ReleaseGrace {

    private var backdrop: DragBackground? = null

    // Сдвиг выделения в экранных пикселях: масштаб в «грации» не меняется (см. [usable]),
    // поэтому пересчёт world→screen уже не нужен.
    private var shiftScreenX = 0f
    private var shiftScreenY = 0f

    private var keyScale = Double.NaN
    private var keyOffsetX = Double.NaN
    private var keyOffsetY = Double.NaN
    private var keyWidthPx = -1
    private var keyHeightPx = -1
    private var keySelectionFingerprint = 0L

    // Список штрихов, к которому относится снимок. В момент коммита новый список ещё не
    // наблюдался (он появится в следующей композиции), поэтому принимаем его при первом
    // кадре, а дальше сравниваем по ссылке: любая следующая мутация — новая ссылка — сброс.
    private var committedStrokes: List<Stroke>? = null

    // Тик для перерисовки обоих слоёв Canvas: снимок включился/сбросился.
    private val _version = mutableIntStateOf(0)
    val version: Int get() = _version.intValue

    val hasContent: Boolean get() = backdrop != null
    val sceneImage: ImageBitmap? get() = backdrop?.image
    val selection: SelectionRaster? get() = backdrop?.selection
    val dragShiftScreenX: Float get() = shiftScreenX
    val dragShiftScreenY: Float get() = shiftScreenY

    /**
     * Запоминает последний кадр драга. Вызывается из жеста **до** `onMoveSelectedStrokes`,
     * пока кэш фона ещё валиден для текущего набора штрихов.
     */
    fun capture(
        backdrop: DragBackground?,
        dx: Double,
        dy: Double,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int,
        selectedIds: Set<Long>
    ) {
        // Без растра выделения снимок неполный: сцена выделенных штрихов не содержит,
        // и после отпускания выделение исчезло бы до готовности LOD-растра.
        if (backdrop == null || backdrop.selection == null) return
        if (widthPx <= 0 || heightPx <= 0) return
        backdrop.retain()
        this.backdrop?.release()
        this.backdrop = backdrop
        shiftScreenX = (dx * viewport.scale).toFloat()
        shiftScreenY = (dy * viewport.scale).toFloat()
        keyScale = viewport.scale
        keyOffsetX = viewport.offsetX
        keyOffsetY = viewport.offsetY
        keyWidthPx = widthPx
        keyHeightPx = heightPx
        keySelectionFingerprint = selectionFingerprint(selectedIds)
        committedStrokes = null
        _version.intValue++
    }

    /**
     * Актуален ли снимок для этого кадра. **Чистое чтение** — безопасно для draw-фазы:
     * ничего не сбрасывает и не «усыновляет».
     *
     * Пока список штрихов ещё не «усыновлён» ([committedStrokes] == null), снимок
     * считается пригодным: [usable] сделает привязку из эффекта. Это нужно, чтобы первый
     * кадр после коммита не проскочил вектором (с миганием суб-пиксельных штрихов).
     */
    fun isUsable(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ): Boolean {
        if (backdrop == null) return false
        if (widthPx != keyWidthPx || heightPx != keyHeightPx) return false
        if (viewport.scale != keyScale ||
            viewport.offsetX != keyOffsetX ||
            viewport.offsetY != keyOffsetY ||
            selectionFingerprint(selectedIds) != keySelectionFingerprint
        ) {
            return false
        }
        val adopted = committedStrokes ?: return true
        return adopted === allStrokes
    }

    /**
     * Проверка + инвалидация снимка. **Только из эффекта** (меняет состояние):
     * неактуальный снимок сбрасывается, а первый подходящий список штрихов
     * «усыновляется» как коммитнутый.
     */
    fun usable(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ): Boolean {
        if (!isUsable(allStrokes, selectedIds, viewport, widthPx, heightPx)) {
            clear()
            return false
        }
        if (committedStrokes == null) {
            committedStrokes = allStrokes
        }
        return true
    }

    /** Сбрасывает снимок; битмапы отпускаются сборщиком мусора. */
    fun clear() {
        if (backdrop == null) return
        backdrop?.release()
        backdrop = null
        committedStrokes = null
        keyWidthPx = -1
        keyHeightPx = -1
        keySelectionFingerprint = 0L
        _version.intValue++
    }
}
