package com.infinitecanvas.board.presentation.screen.board

import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Единый снимок истории undo/redo: штрихи + картинки + выделение. Штрихи — PersistentList
// (дешёвые снапшоты), картинки — immutable список, выделение — Set. Снимок хранит ссылки,
// поэтому дёшев и не копирует геометрию.
internal data class BoardSnapshot(
    val strokes: PersistentList<Stroke>,
    val images: List<BoardImage>,
    val selectedStrokeIds: Set<Long>,
    val selectionContour: List<StrokePoint> = emptyList()
)


internal class BoardHistory {
    private val undoStack = ArrayDeque<BoardSnapshot>()
    private val redoStack = ArrayDeque<BoardSnapshot>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        _canUndo.value = false
        _canRedo.value = false
    }

    fun record(snapshot: BoardSnapshot) {
        if (undoStack.size >= MAX_HISTORY) {
            undoStack.removeFirst()
        }
        undoStack.addLast(snapshot)
        redoStack.clear()
        _canUndo.value = true
        _canRedo.value = false
    }

    fun undo(current: BoardSnapshot): BoardSnapshot? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(current)
        val previous = undoStack.removeLast()
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = true
        return previous
    }

    fun redo(current: BoardSnapshot): BoardSnapshot? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(current)
        val next = redoStack.removeLast()
        _canUndo.value = true
        _canRedo.value = redoStack.isNotEmpty()
        return next
    }

    fun protectedImageFileNames(currentImages: List<BoardImage>): Set<String> {
        val protected = HashSet<String>()
        currentImages.forEach { protected.add(it.fileName) }
        undoStack.forEach { snapshot -> snapshot.images.forEach { protected.add(it.fileName) } }
        redoStack.forEach { snapshot -> snapshot.images.forEach { protected.add(it.fileName) } }
        return protected
    }

    private companion object {
        const val MAX_HISTORY = 40
    }
}
