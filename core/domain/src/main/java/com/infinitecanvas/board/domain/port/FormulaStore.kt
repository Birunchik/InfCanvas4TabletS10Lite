package com.infinitecanvas.board.domain.port

import android.net.Uri
import com.infinitecanvas.board.domain.model.Stroke

/** Коллекция общая для всех досок. Экспорт сохраняет локальные копии. */
interface FormulaStore {
    suspend fun count(): Int
    suspend fun save(boardId: Long, strokes: List<Stroke>, latex: String)
    suspend fun export(destination: Uri)
}

/** Сохраняем порядок доски. Устаревшее выделение не должно дать неполную формулу. */
fun formulaStrokes(strokes: List<Stroke>, ids: Set<Long>): List<Stroke> {
    if (ids.isEmpty()) return emptyList()
    val selected = strokes.filter { it.id in ids }
    return if (selected.size == ids.size) selected else emptyList()
}
