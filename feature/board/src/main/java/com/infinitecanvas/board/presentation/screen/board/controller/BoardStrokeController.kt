package com.infinitecanvas.board.presentation.screen.board.controller

import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.domain.spatial.ScribbleGesture
import com.infinitecanvas.board.domain.spatial.StrokeCrossing
import com.infinitecanvas.board.presentation.canvas.computeSelectionWorldBounds
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// Штрихи — PersistentList: снапшоты истории хранят ссылку на старую версию, а не
// копию, поэтому undo/redo дешёвые и не могут испортить текущий список.
//
// История живёт в BoardViewModel (единая для штрихов/картинок/выделения), а контроллер
// лишь сообщает «сейчас произойдёт мутация» через onBeforeMutation. Группировка ластика —
// здесь: один onBeforeMutation на непрерывный жест ластика.
internal class BoardStrokeController(
    scope: CoroutineScope,
    private val idGenerator: IdGenerator,
    private val onContentChanged: () -> Unit,
    private val onSelectionActivated: () -> Unit,
    private val onBeforeMutation: () -> Unit,
    private val scribbleEraseEnabled: () -> Boolean
) {
    private val _strokes = MutableStateFlow<PersistentList<Stroke>>(persistentListOf())
    val strokes: StateFlow<PersistentList<Stroke>> = _strokes.asStateFlow()

    private val _selectedStrokeIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedStrokeIds: StateFlow<Set<Long>> = _selectedStrokeIds.asStateFlow()

    private val _selectionContour = MutableStateFlow<List<StrokePoint>>(emptyList())
    val selectionContour: StateFlow<List<StrokePoint>> = _selectionContour.asStateFlow()

    private val _selectionBounds = MutableStateFlow<WorldBounds?>(null)
    val selectionBounds: StateFlow<WorldBounds?> = _selectionBounds.asStateFlow()

    // Мутабельный quadtree: insert/remove/update обновляют in-place, StateFlow не эмитит
    // на мутациях (тот же instance по ==). Эмитит только при замене instance
    // (setInitialStrokes). undo/redo идёт через in-place update и сигналит перерисовку
    // отдельным тиком (contentTick ниже).
    private val _quadtree = MutableStateFlow(Quadtree.build(emptyList()))
    val quadtree: StateFlow<Quadtree> = _quadtree.asStateFlow()

    // Версия контента штрихов: инкрементится при undo/redo (in-place update quadtree),
    // чтобы Canvas перерисовался — иначе StateFlow не эмитит и штрих остался бы виден.
    private val _contentTick = MutableStateFlow(0)
    val contentTick: StateFlow<Int> = _contentTick.asStateFlow()

    private val _clipboardStrokes = MutableStateFlow<List<Stroke>>(emptyList())
    val hasClipboardContent: StateFlow<Boolean> = _clipboardStrokes
        .map { it.isNotEmpty() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    private var pasteCascadeCount = 0

    // Группировка ластика: непрерывный жест (до отпускания) = одна мутация истории.
    private var eraseSessionActive = false
    private var eraseHistoryRecorded = false

    // Инвариант: _selectionBounds = computeSelectionWorldBounds(_strokes, _selectedStrokeIds).
    private fun recomputeSelectionBounds() {
        val ids = _selectedStrokeIds.value
        if (ids.isEmpty()) {
            _selectionBounds.value = null
            _selectionContour.value = emptyList()
            return
        }
        _selectionBounds.value = computeSelectionWorldBounds(ids, boundsIndex())
    }

    private var boundsIndexDirty = true
    private var cachedBoundsById: Map<Long, WorldBounds>? = null

    // Объединение bounds всех штрихов — вход для динамического минимального зума.
    // Считается лениво и живёт под тем же флагом, что индекс bounds, поэтому
    // любая мутация списка штрихов сбрасывает и его.
    private var cachedAllBounds: WorldBounds? = null
    private var allBoundsComputed = false

    private fun invalidateBoundsIndex() {
        boundsIndexDirty = true
        cachedBoundsById = null
        cachedAllBounds = null
        allBoundsComputed = false
    }

    /**
     * Union bounds всех штрихов в world-координатах или null, если доска пуста.
     * Нужен, чтобы ViewportController держал минимальный зум по содержимому.
     */
    fun allStrokesBounds(): WorldBounds? {
        if (allBoundsComputed) return cachedAllBounds

        val strokes = _strokes.value
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in strokes.indices) {
            val b = strokes[i].bounds
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
        }

        cachedAllBounds = if (minX <= maxX && minY <= maxY) {
            WorldBounds(minX = minX, minY = minY, maxX = maxX, maxY = maxY)
        } else {
            null
        }
        allBoundsComputed = true
        return cachedAllBounds
    }

    private fun boundsIndex(): Map<Long, WorldBounds> {
        val cached = cachedBoundsById
        if (!boundsIndexDirty && cached != null) return cached

        val strokes = _strokes.value
        val result = HashMap<Long, WorldBounds>(strokes.size * 2)
        for (i in strokes.indices) {
            val s = strokes[i]
            result[s.id] = s.bounds
        }
        cachedBoundsById = result
        boundsIndexDirty = false
        return result
    }

    /**
     * Инициализирует начальный набор штрихов при открытии доски.
     * Сбрасывает выделение и перестраивает пространственный индекс Quadtree.
     */
    fun setInitialStrokes(strokes: List<Stroke>) {
        _selectedStrokeIds.value = emptySet()
        _selectionBounds.value = null
        _selectionContour.value = emptyList()
        val persistent = strokes.toPersistentList()
        _strokes.value = persistent
        invalidateBoundsIndex()
        _quadtree.value = Quadtree.build(persistent)
    }

    /** Восстанавливает штрихи из снапшота истории (undo/redo). */
    fun restoreStrokes(strokes: PersistentList<Stroke>) {
        _strokes.value = strokes
        invalidateBoundsIndex()
        _quadtree.value.update(strokes)  // in-place, инкрементально: трогает только изменившиеся штрихи
        _contentTick.value++  // явно сигналим перерисовку (in-place update не эмитит quadtree StateFlow)
    }

    /** Восстанавливает выделение из снапшота истории. */
    fun restoreSelection(ids: Set<Long>, contour: List<StrokePoint> = emptyList()) {
        _selectionContour.value = if (ids.isEmpty()) emptyList() else contour.toList()
        _selectedStrokeIds.value = ids
        recomputeSelectionBounds()
    }

    /** Начинает сессию группировки стёртых штрихов (непрерывный жест ластика). */
    fun beginEraseSession() {
        eraseSessionActive = true
        eraseHistoryRecorded = false
    }

    /** Завершает сессию группировки ластика при отпускании пальца/стилуса. */
    fun endEraseSession() {
        eraseSessionActive = false
        eraseHistoryRecorded = false
    }

    /**
     * Завершает рисование нового штриха, фиксирует его в списке, добавляет в Quadtree
     * и проверяет на перечёркивание (Scribble-Erase), если включена соответствующая фича.
     */
    fun onStrokeCommitted(stroke: Stroke): ScribbleGesture? {
        onBeforeMutation()
        val currentList = _strokes.value
        _strokes.value = currentList.adding(stroke)
        invalidateBoundsIndex()
        _quadtree.value.insert(stroke)  // in-place, без эмита

        // Удаление целей и самого жеста входит в тот же шаг истории.
        val gesture = if (scribbleEraseEnabled() && stroke.brush.type == BrushType.BALLPOINT) {
            StrokeCrossing.recognize(stroke)
        } else null
        if (gesture != null) {
            val crossedIds = StrokeCrossing.findCrossedIds(stroke, _quadtree.value, gesture)
            if (crossedIds.isNotEmpty()) {
                removeStrokesInternal(crossedIds + stroke.id)
            }
        }

        onContentChanged()
        return gesture
    }

    private fun removeStrokesInternal(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val currentList = _strokes.value
        val filtered = currentList.removingAll { it.id in ids }
        if (filtered.size == currentList.size) return

        _strokes.value = filtered
        invalidateBoundsIndex()
        ids.forEach { _quadtree.value.remove(it) }

        val selected = _selectedStrokeIds.value
        if (selected.isNotEmpty() && selected.any { it in ids }) {
            _selectedStrokeIds.value = selected - ids
            recomputeSelectionBounds()
        }
    }

    /**
     * Стирайет штрихи по их ID. В рамках активной сессии ластика запись в историю [onBeforeMutation]
     * выполняется только один раз при первом стирании в текущем жесте.
     */
    fun eraseStrokesByIds(idsToRemove: Set<Long>) {
        if (idsToRemove.isEmpty()) return
        val currentList = _strokes.value
        val filtered = currentList.removingAll { it.id in idsToRemove }
        if (filtered.size == currentList.size) return

        // Непрерывный жест ластика = одна мутация истории (2.1).
        if (!eraseSessionActive || !eraseHistoryRecorded) {
            onBeforeMutation()
            eraseHistoryRecorded = true
        }

        _strokes.value = filtered
        invalidateBoundsIndex()
        idsToRemove.forEach { _quadtree.value.remove(it) }

        val selected = _selectedStrokeIds.value
        if (selected.isNotEmpty() && selected.any { it in idsToRemove }) {
            _selectedStrokeIds.value = selected - idsToRemove
            recomputeSelectionBounds()
        }

        onContentChanged()
    }

    /** Выделяет указанный набор штрихов и вычисляет общую рамку выделения. */
    fun selectStrokes(ids: Set<Long>, contour: List<StrokePoint> = emptyList()) {
        _selectionContour.value = if (ids.isEmpty()) emptyList() else contour.toList()
        _selectedStrokeIds.value = ids
        recomputeSelectionBounds()

        if (ids.isNotEmpty()) {
            onSelectionActivated()
        }
    }

    /** Снимает выделение со всех штрихов. */
    fun clearSelection() {
        _selectedStrokeIds.value = emptySet()
        _selectionBounds.value = null
        _selectionContour.value = emptyList()
    }

    /** Удаляет все выделенные штрихи с созданием записи в истории undo/redo. */
    fun deleteSelectedStrokes() {
        val ids = _selectedStrokeIds.value
        if (ids.isEmpty()) return
        val currentList = _strokes.value
        val filtered = currentList.removingAll { it.id in ids }
        if (filtered.size != currentList.size) {
            onBeforeMutation()
            _strokes.value = filtered
            invalidateBoundsIndex()
            ids.forEach { _quadtree.value.remove(it) }
            onContentChanged()
        }
        _selectedStrokeIds.value = emptySet()
        _selectionBounds.value = null
        _selectionContour.value = emptyList()
    }

    /**
     * Сдвигает выделенные штрихи на смещение ([dx], [dy]) в мировых координатах.
     * Обновляет Quadtree за счет предварительного удаления старых узлов и вставки новых bounds.
     */
    fun moveSelectedStrokes(dx: Double, dy: Double) {
        val ids = _selectedStrokeIds.value
        if (ids.isEmpty() || (dx == 0.0 && dy == 0.0)) return
        onBeforeMutation()
        val currentList = _strokes.value

        val movedStrokes = ArrayList<Stroke>(ids.size)
        _strokes.value = currentList
            .map { stroke ->
                if (stroke.id in ids) {
                    val moved = stroke.translated(dx, dy)
                    movedStrokes.add(moved)
                    moved
                } else stroke
            }
            .toPersistentList()

        invalidateBoundsIndex()

        ids.forEach { _quadtree.value.remove(it) }
        movedStrokes.forEach { _quadtree.value.insert(it) }

        _selectionBounds.value?.let { b ->
            _selectionBounds.value = WorldBounds(
                minX = b.minX + dx,
                minY = b.minY + dy,
                maxX = b.maxX + dx,
                maxY = b.maxY + dy
            )
        }

        _selectionContour.value = _selectionContour.value.map { it.copy(x = it.x + dx, y = it.y + dy) }
        onContentChanged()
    }

    /** Копирует текущее выделение штрихов во внутренний буфер обмена. */
    fun copySelectedStrokes() {
        val ids = _selectedStrokeIds.value
        if (ids.isEmpty()) return
        val copied = _strokes.value.filter { it.id in ids }
        if (copied.isNotEmpty()) {
            _clipboardStrokes.value = copied
            pasteCascadeCount = 0
        }
    }

    /**
     * Вставляет штрихи из буфера обмена со смещением каскадом и генерацией новых уникальных ID.
     */
    fun pasteClipboardStrokes() {
        val clipboard = _clipboardStrokes.value
        if (clipboard.isEmpty()) return

        onBeforeMutation()
        pasteCascadeCount++
        val offsetStep = 28.0 * pasteCascadeCount

        val pastedStrokes = clipboard.map { stroke ->
            stroke
                .translated(offsetStep, offsetStep)
                .copy(id = idGenerator.next())
        }

        val currentList = _strokes.value
        _strokes.value = currentList.addingAll(pastedStrokes)
        invalidateBoundsIndex()
        pastedStrokes.forEach { _quadtree.value.insert(it) }

        val newIds = pastedStrokes.mapTo(HashSet(pastedStrokes.size)) { it.id }
        _selectionContour.value = emptyList()
        _selectedStrokeIds.value = newIds
        recomputeSelectionBounds()
        onSelectionActivated()
        onContentChanged()
    }
}
