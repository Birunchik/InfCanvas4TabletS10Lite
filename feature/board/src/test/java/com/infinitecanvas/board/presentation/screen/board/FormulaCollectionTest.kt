package com.infinitecanvas.board.presentation.screen.board

import android.net.Uri
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.port.FormulaStore
import com.infinitecanvas.board.testing.MainDispatcherRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FormulaCollectionTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun savesOnlySelectionInBoardOrderAndAllowsRetry() {
        val samples = mutableListOf<List<Stroke>>()
        var fail = true
        val collection = FormulaCollection(object : FormulaStore {
            override suspend fun count() = samples.size
            override suspend fun save(boardId: Long, strokes: List<Stroke>, latex: String) {
                if (fail) error("disk full")
                samples.add(strokes)
            }
            override suspend fun export(destination: Uri) = Unit
        })
        val strokes = listOf(3L, 2L, 1L).map {
            Stroke.create(it, listOf(StrokePoint(0.0, 1.0, 1f)), Brush())
        }
        collection.open(5, strokes, setOf(1L, 3L))
        collection.latex = "x"
        collection.save()
        assertTrue(collection.visible)
        assertEquals("x", collection.latex)
        fail = false
        collection.save()
        assertFalse(collection.visible)
        assertEquals(listOf(3L, 1L), samples.single().map { it.id })
        collection.open(5, strokes, emptySet())
        collection.save()
        assertEquals(1, samples.size)
        assertEquals(1, collection.count)
    }
}
