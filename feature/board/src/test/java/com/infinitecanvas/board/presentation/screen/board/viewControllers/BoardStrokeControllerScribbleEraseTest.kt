package com.infinitecanvas.board.presentation.screen.board.viewControllers

import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.testing.FakeIdGenerator
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Test

class BoardStrokeControllerScribbleEraseTest {

    private val scope = TestScope(StandardTestDispatcher())
    private val idGenerator = FakeIdGenerator()

    private fun controller(scribbleEraseEnabled: Boolean) = BoardStrokeController(
        scope = scope,
        idGenerator = idGenerator,
        onContentChanged = {},
        onSelectionActivated = {},
        onBeforeMutation = {},
        scribbleEraseEnabled = { scribbleEraseEnabled }
    )

    // Горизонтальный штрих на y=50.
    private fun horizontal(id: Long) = Stroke.create(
        id = id,
        points = listOf(StrokePoint(0.0, 50.0, 1f), StrokePoint(100.0, 50.0, 1f)),
        brush = Brush()
    )

    // Зигзаг, четырежды пересекающий горизонталь (в x=10/30/50/70) с чередованием направления.
    private fun zigzag(id: Long) = Stroke.create(
        id = id,
        points = listOf(
            StrokePoint(10.0, 0.0, 1f),
            StrokePoint(10.0, 100.0, 1f),
            StrokePoint(30.0, 100.0, 1f),
            StrokePoint(30.0, 0.0, 1f),
            StrokePoint(50.0, 0.0, 1f),
            StrokePoint(50.0, 100.0, 1f),
            StrokePoint(70.0, 100.0, 1f),
            StrokePoint(70.0, 0.0, 1f)
        ),
        brush = Brush()
    )

    // Зигзаг с двумя пересечениями (вниз на x=30, вверх на x=70) — ниже порога 4.
    private fun twoCrossZigzag(id: Long) = Stroke.create(
        id = id,
        points = listOf(
            StrokePoint(30.0, 0.0, 1f),
            StrokePoint(30.0, 100.0, 1f),
            StrokePoint(70.0, 100.0, 1f),
            StrokePoint(70.0, 0.0, 1f)
        ),
        brush = Brush()
    )

    // Одиночное вертикальное пересечение в x=50.
    private fun singleCross(id: Long) = Stroke.create(
        id = id,
        points = listOf(StrokePoint(50.0, 0.0, 1f), StrokePoint(50.0, 100.0, 1f)),
        brush = Brush()
    )

    @Test
    fun `zigzag deletes crossed stroke and itself when enabled`() {
        val c = controller(scribbleEraseEnabled = true)
        c.onStrokeCommitted(horizontal(1L))
        c.onStrokeCommitted(zigzag(2L))

        // Перечёркнутый штрих И сам штрих-перечёркивание исчезают.
        assertEquals(emptyList<Long>(), c.strokes.value.map { it.id })
    }

    @Test
    fun `two crossings do not delete`() {
        val c = controller(scribbleEraseEnabled = true)
        c.onStrokeCommitted(horizontal(1L))
        c.onStrokeCommitted(twoCrossZigzag(2L))

        assertEquals(setOf(1L, 2L), c.strokes.value.map { it.id }.toSet())
    }

    @Test
    fun `single crossing does not delete`() {
        val c = controller(scribbleEraseEnabled = true)
        c.onStrokeCommitted(horizontal(1L))
        c.onStrokeCommitted(singleCross(2L))

        assertEquals(setOf(1L, 2L), c.strokes.value.map { it.id }.toSet())
    }

    @Test
    fun `disabled does not delete`() {
        val c = controller(scribbleEraseEnabled = false)
        c.onStrokeCommitted(horizontal(1L))
        c.onStrokeCommitted(zigzag(2L))

        assertEquals(setOf(1L, 2L), c.strokes.value.map { it.id }.toSet())
    }
}
