package com.infinitecanvas.board.presentation.screen.board

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.port.FormulaStore
import com.infinitecanvas.board.domain.port.formulaStrokes
import com.infinitecanvas.feature.board.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal class FormulaCollection(private val store: FormulaStore) : ViewModel() {
    private val notices = Channel<Int>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()
    private var boardId = 0L
    private var selection = emptyList<Stroke>()
    val size get() = selection.size
    var visible by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var count by mutableStateOf<Int?>(null)
        private set
    var latex by mutableStateOf("")

    fun open(id: Long, strokes: List<Stroke>, ids: Set<Long>) {
        if (visible) return
        boardId = id
        selection = formulaStrokes(strokes, ids)
        visible = true
        count = null
        perform { count = store.count() }
    }

    fun close() {
        if (busy) return
        clearDialog()
    }

    private fun clearDialog() {
        visible = false
        selection = emptyList()
        latex = ""
    }

    fun save() {
        if (selection.isEmpty()) return
        perform {
            store.save(boardId, selection, latex)
            clearDialog()
            notices.send(R.string.formula_saved)
        }
    }

    fun export(uri: Uri) = perform {
        store.export(uri)
        notices.send(R.string.formula_exported)
    }

    private fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notices.send(R.string.formula_error)
            } finally {
                busy = false
            }
        }
    }
}
