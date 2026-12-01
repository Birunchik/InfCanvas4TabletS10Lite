package com.infinitecanvas.board.presentation.screen.board.viewControllers

import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.spatial.Quadtree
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

    private val _selectionBounds = MutableStateFlow<WorldBounds?>(null)
    val selectionBounds: StateFlow<WorldBounds?> = _selectionBounds.asStateFlow()

    // Мутабельный quadtree: insert/remove обновляют in-place, StateFlow не эмитит
    // на мутациях (тот же instance по ==). Эмитит только при замене instance
    // (undo/redo, setInitialStrokes) — чтобы UI перерисовал с новым деревом.
    private val _quadtree = MutableStateFlow(Quadtree.build(emptyList()))
    val quadtree: StateFlow<Quadtree> = _quadtree.asStateFlow()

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
            return
        }
        _selectionBounds.value = computeSelectionWorldBounds(ids, boundsIndex())
    }

    private var boundsIndexDirty = true
    private var cachedBoundsById: Map<Long, WorldBounds>? = null

    private fun invalidateBoundsIndex() {
        boundsIndexDirty = true
        cachedBoundsById = null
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

    // История не переживает загрузку; выделение сбрасывается — id из старого документа невалидны.
    fun setInitialStrokes(strokes: List<Stroke>) {
        _selectedStrokeIds.value = emptySet()
        _selectionBounds.value = null
        val persistent = strokes.toPersistentList()
        _strokes.value = persistent
        invalidateBoundsIndex()
        _quadtree.value = Quadtree.build(persistent)
    }

    /** Восстанавливает штрихи из снапшота истории (undo/redo). */
    fun restoreStrokes(strokes: PersistentList<Stroke>) {
        _strokes.value = strokes
        invalidateBoundsIndex()
        _quadtree.value = Quadtree.build(strokes)
    }

    /** Восстанавливает выделение из снапшота истории. */
    fun restoreSelection(ids: Set<Long>) {
        _selectedStrokeIds.value = ids
        recomputeSelectionBounds()
    }

    fun beginEraseSession() {
        eraseSessionActive = true
        eraseHistoryRecorded = false
    }

    fun endEraseSession() {
        eraseSessionActive = false
        eraseHistoryRecorded = false
    }

    fun onStrokeCommitted(stroke: Stroke) {
        onBeforeMutation()
        val currentList = _strokes.value
        _strokes.value = currentList.adding(stroke)
        invalidateBoundsIndex()
        _quadtree.value.insert(stroke)  // in-place, без эмита

        // Scribble-erase: ручка удаляет штрихи, которые перечеркнула несколько раз.
        // Удаление — в тот же undo-шаг, что и сам штрих (история уже записана выше).
        if (scribbleEraseEnabled() && stroke.brush.type == BrushType.BALLPOINT) {
            val candidates = ArrayList<Stroke>(16)
            _quadtree.value.query(stroke.bounds, candidates)
            val crossedIds = StrokeCrossing.findCrossedIds(stroke, candidates, minCrossings = 2)
            removeStrokesInternal(crossedIds)
        }

        onContentChanged()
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

    fun selectStrokes(ids: Set<Long>) {
        _selectedStrokeIds.value = ids
        recomputeSelectionBounds()

        if (ids.isNotEmpty()) {
            onSelectionActivated()
        }
    }

    fun clearSelection() {
        _selectedStrokeIds.value = emptySet()
        _selectionBounds.value = null
    }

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
    }

    // Сначала remove старых id, потом insert перемещённых: insert по существующему id
    // оставил бы в quadtree orphan-узел со старыми bounds.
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

        onContentChanged()
    }

    fun copySelectedStrokes() {
        val ids = _selectedStrokeIds.value
        if (ids.isEmpty()) return
        val copied = _strokes.value.filter { it.id in ids }
        if (copied.isNotEmpty()) {
            _clipboardStrokes.value = copied
            pasteCascadeCount = 0
        }
    }

    // id берётся у генератора: nanoTime давал значения, не связанные с порядком
    // создания (на нём держится порядок наложения) и не гарантировал уникальность.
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
        _selectedStrokeIds.value = newIds
        recomputeSelectionBounds()
        onSelectionActivated()
        onContentChanged()
    }
}
