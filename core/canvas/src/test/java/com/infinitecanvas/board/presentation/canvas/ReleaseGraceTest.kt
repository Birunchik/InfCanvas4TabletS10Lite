package com.infinitecanvas.board.presentation.canvas

import androidx.compose.ui.graphics.ImageBitmap
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.raster.DragBackground
import com.infinitecanvas.board.presentation.canvas.raster.ReleaseGrace
import com.infinitecanvas.board.presentation.canvas.raster.SelectionRaster
import com.infinitecanvas.board.presentation.canvas.raster.visibleStrokesFor
import com.infinitecanvas.board.testing.BrushFixtures
import com.infinitecanvas.board.testing.StrokeRealFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Тесты снимка «грациозного отпускания» (ReleaseGrace.kt).
 *
 * С Unconfined-диспетчерами и без CoroutineScope класс чистый: вся логика — сравнение
 * ключа и инвалидация. Пиксели здесь не нужны, но `ImageBitmap` требует NATIVE-графики.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseGraceTest {

    private val viewport = ViewportState(offsetX = 5.0, offsetY = 7.0, scale = 0.2)

    private fun sampleBackdrop(): DragBackground = DragBackground(
        image = ImageBitmap(16, 16),
        worldBounds = WorldBounds(0.0, 0.0, 100.0, 100.0),
        selection = SelectionRaster(ImageBitmap(8, 8), left = 12, top = 24)
    )

    private fun capture(
        grace: ReleaseGrace,
        strokes: List<Stroke> = ArrayList(),
        selected: Set<Long> = setOf(1L),
        viewport: ViewportState = this.viewport,
        widthPx: Int = 320,
        heightPx: Int = 240,
        dx: Double = 10.0,
        dy: Double = -4.0,
        backdrop: DragBackground? = sampleBackdrop()
    ) {
        grace.capture(
            backdrop = backdrop,
            dx = dx,
            dy = dy,
            viewport = viewport,
            widthPx = widthPx,
            heightPx = heightPx,
            selectedIds = selected
        )
    }

    @Test
    fun `captured snapshot is usable for the same key`() {
        val grace = ReleaseGrace()
        val strokes = ArrayList<Stroke>()
        capture(grace, strokes)

        assertTrue(grace.hasContent)
        assertTrue(
            "снимок обязан быть пригоден при том же вьюпорте, размере и выделении",
            grace.usable(strokes, setOf(1L), viewport, 320, 240)
        )
    }

    @Test
    fun `drag shift is stored in screen pixels`() {
        val grace = ReleaseGrace()
        capture(grace, dx = 10.0, dy = -4.0)

        // scale = 0.2 → сдвиг в экранных пикселях: dx*scale, dy*scale.
        assertEquals(2.0f, grace.dragShiftScreenX, 1e-4f)
        assertEquals(-0.8f, grace.dragShiftScreenY, 1e-4f)
    }

    @Test
    fun `isUsable is a pure read and usable performs invalidation`() {
        val grace = ReleaseGrace()
        val strokes = ArrayList<Stroke>()
        capture(grace, strokes)

        val zoomed = viewport.copy(scale = 0.25)
        assertFalse(grace.isUsable(strokes, setOf(1L), zoomed, 320, 240))
        assertTrue("draw-фаза не должна сбрасывать снимок", grace.hasContent)

        // А эффект (usable) — сбрасывает.
        assertFalse(grace.usable(strokes, setOf(1L), zoomed, 320, 240))
        assertFalse(grace.hasContent)
    }

    @Test
    fun `snapshot is dropped when the viewport changes`() {
        val grace = ReleaseGrace()
        val strokes = ArrayList<Stroke>()
        capture(grace, strokes)

        val zoomed = viewport.copy(scale = 0.25)
        assertFalse(grace.usable(strokes, setOf(1L), zoomed, 320, 240))
        assertFalse("неактуальный снимок обязан сброситься", grace.hasContent)
    }

    @Test
    fun `snapshot is dropped when the canvas size changes`() {
        val grace = ReleaseGrace()
        val strokes = ArrayList<Stroke>()
        capture(grace, strokes)

        assertFalse(grace.usable(strokes, setOf(1L), viewport, 321, 240))
        assertFalse(grace.hasContent)
    }

    @Test
    fun `snapshot is dropped when the selection changes`() {
        val grace = ReleaseGrace()
        val strokes = ArrayList<Stroke>()
        capture(grace, strokes, selected = setOf(1L))

        assertFalse(grace.usable(strokes, setOf(1L, 2L), viewport, 320, 240))
        assertFalse(grace.hasContent)
    }

    @Test
    fun `snapshot is dropped when strokes are mutated again`() {
        val grace = ReleaseGrace()
        val committed = ArrayList<Stroke>()
        capture(grace, committed)

        // Первый кадр после коммита: список принимается как «тот самый».
        assertTrue(grace.usable(committed, setOf(1L), viewport, 320, 240))

        // Любая следующая мутация (undo, стирание) даёт новый экземпляр — снимок устарел.
        val mutated = ArrayList<Stroke>()
        assertFalse(grace.usable(mutated, setOf(1L), viewport, 320, 240))
        assertFalse(grace.hasContent)
    }

    @Test
    fun `capture without a backdrop does nothing`() {
        val grace = ReleaseGrace()
        capture(grace, backdrop = null)

        assertFalse(grace.hasContent)
        assertEquals(0, grace.version)
    }

    @Test
    fun `capture without a selection raster does nothing`() {
        val grace = ReleaseGrace()
        // Сцена выделенных штрихов не содержит: без их растра после отпускания выделение
        // исчезло бы до готовности LOD-растра.
        val noSelection = DragBackground(
            image = ImageBitmap(16, 16),
            worldBounds = WorldBounds(0.0, 0.0, 100.0, 100.0),
            selection = null
        )
        capture(grace, backdrop = noSelection)

        assertFalse(grace.hasContent)
    }

    @Test
    fun `clear drops the snapshot and bumps the version`() {
        val grace = ReleaseGrace()
        capture(grace)
        val versionBefore = grace.version

        grace.clear()

        assertFalse(grace.hasContent)
        assertTrue("слои обязаны узнать о сбросе", grace.version > versionBefore)
    }

    /**
     * Свойство, на котором держится вся «грация»: при чистом перемещении выделения набор
     * штрихов фона не меняется — выделенные в него не входят. Значит снимок фона остаётся
     * верным, а двигать нужно только растр выделения.
     */
    @Test
    fun `base raster set is invariant under a selection move`() {
        val selected = listOf(dot(1, 20.0, 20.0), dot(2, 40.0, 40.0))
        val other = listOf(dot(3, 60.0, 60.0))
        val before = selected + other
        val after = selected.map { it.translated(15.0, -7.0) } + other
        val rect = WorldBounds(0.0, 0.0, 100.0, 100.0)
        val selectedIds = setOf(1L, 2L)

        val beforeIds = visibleStrokesFor(before, selectedIds, rect).map { it.id }
        val afterIds = visibleStrokesFor(after, selectedIds, rect).map { it.id }

        assertEquals(beforeIds, afterIds)
    }

    private fun dot(id: Long, x: Double, y: Double): Stroke = StrokeRealFixtures.withExplicitBounds(
        id = id,
        points = listOf(StrokePoint(x, y, 0.5f)),
        brush = BrushFixtures.brush(BrushType.BALLPOINT),
        bounds = WorldBounds(x - 5.0, y - 5.0, x + 5.0, y + 5.0)
    )
}
