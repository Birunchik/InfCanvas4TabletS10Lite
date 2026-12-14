package com.infinitecanvas.board.presentation.canvas

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.raster.ReleaseGrace
import com.infinitecanvas.board.presentation.canvas.raster.SelectionDragBackground
import com.infinitecanvas.board.presentation.canvas.raster.visibleStrokesFor
import com.infinitecanvas.board.presentation.canvas.raster.worldBoundsOf
import com.infinitecanvas.board.presentation.canvas.renderer.drawDraggedSelection
import com.infinitecanvas.board.testing.BrushFixtures
import com.infinitecanvas.board.testing.StrokeRealFixtures
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Тесты фона перетаскивания выделения (SelectionDragBackground.kt) и отрисовки
 * выделенных штрихов поверх него (StrokeLayerRenderer.drawDraggedSelection).
 *
 * С Unconfined-диспетчерами генерация растра выполняется синхронно, поэтому можно
 * проверять и кэш, и конкретные пиксели.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionDragBackgroundTest {

    /** Диспетчер, который выполняет задачи только по [runNext]: нужно, чтобы поймать
     *  момент, когда сборка старого ключа ещё «в полёте», а запрос уже сменился. */
    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }

        fun runNext() {
            check(queue.isNotEmpty()) { "в очереди нет задач" }
            queue.removeFirst().run()
        }
    }

    private fun newBackground(dispatcher: CoroutineDispatcher = Dispatchers.Unconfined) =
        SelectionDragBackground(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            generationDispatcher = dispatcher
        )

    private fun dot(id: Long, x: Double, y: Double): Stroke = StrokeRealFixtures.withExplicitBounds(
        id = id,
        points = listOf(StrokePoint(x, y, 0.5f)),
        brush = BrushFixtures.brush(BrushType.BALLPOINT),
        bounds = WorldBounds(x - 5.0, y - 5.0, x + 5.0, y + 5.0)
    )

    private fun hasInk(bitmap: Bitmap, cx: Int, cy: Int, radius: Int = 8): Boolean {
        for (y in (cy - radius)..(cy + radius)) {
            if (y < 0 || y >= bitmap.height) continue
            for (x in (cx - radius)..(cx + radius)) {
                if (x < 0 || x >= bitmap.width) continue
                if (bitmap.getPixel(x, y) ushr 24 != 0) return true
            }
        }
        return false
    }

    // --- visibleStrokesFor: что попадает в фон -------------------------------------------

    @Test
    fun `visibleStrokesFor excludes selected strokes`() {
        val visible = listOf(dot(1, 10.0, 10.0), dot(2, 20.0, 20.0))
        val result = visibleStrokesFor(
            strokes = visible,
            excludedIds = setOf(1L),
            worldRect = WorldBounds(0.0, 0.0, 100.0, 100.0)
        )
        assertEquals(listOf(2L), result.map { it.id })
    }

    @Test
    fun `visibleStrokesFor drops strokes outside the world rect`() {
        val strokes = listOf(dot(1, 10.0, 10.0), dot(2, 500.0, 500.0))
        val result = visibleStrokesFor(
            strokes = strokes,
            excludedIds = emptySet(),
            worldRect = WorldBounds(0.0, 0.0, 100.0, 100.0)
        )
        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun `visibleStrokesFor keeps a stroke crossing the rect edge`() {
        // Штрих с bounds (95..105) пересекает правую границу worldRect (x=100).
        val stroke = StrokeRealFixtures.withExplicitBounds(
            id = 7L,
            points = listOf(StrokePoint(100.0, 50.0, 0.5f)),
            brush = BrushFixtures.brush(BrushType.BALLPOINT),
            bounds = WorldBounds(95.0, 45.0, 105.0, 55.0)
        )
        val result = visibleStrokesFor(listOf(stroke), emptySet(), WorldBounds(0.0, 0.0, 100.0, 100.0))
        assertEquals(listOf(7L), result.map { it.id })
    }

    @Test
    fun `worldBoundsOf mirrors viewport transform`() {
        val viewport = ViewportState(offsetX = 10.0, offsetY = 20.0, scale = 2.0)
        val bounds = viewport.worldBoundsOf(0f, 0f, 200f, 100f)
        assertEquals(-5.0, bounds.minX, 1e-6)
        assertEquals(-10.0, bounds.minY, 1e-6)
        assertEquals(95.0, bounds.maxX, 1e-6)
        assertEquals(40.0, bounds.maxY, 1e-6)
    }

    // --- rasterFor: размер, кэш, инвалидация --------------------------------------------

    @Test
    fun `rasterFor builds a screen sized raster`() {
        val background = newBackground()
        val raster = background.rasterFor(
            allStrokes = listOf(dot(1, 50.0, 50.0)),
            selectedIds = emptySet(),
            viewport = ViewportState(),
            widthPx = 320,
            heightPx = 240
        )
        assertNotNull("растр должен собраться синхронно на Unconfined-диспетчере", raster)
        assertEquals(320, raster!!.image.width)
        assertEquals(240, raster.image.height)
    }

    @Test
    fun `rasterFor reuses the raster during one drag`() {
        val background = newBackground()
        val strokes = listOf(dot(1, 50.0, 50.0))
        val first = background.rasterFor(strokes, setOf(2L), ViewportState(), 320, 240)
        val second = background.rasterFor(strokes, setOf(2L), ViewportState(), 320, 240)
        assertSame("внутри одного жеста фон не пересобирается", first, second)
    }

    @Test
    fun `rasterFor rebuilds when the selection changes`() {
        val background = newBackground()
        val strokes = listOf(dot(1, 50.0, 50.0), dot(2, 90.0, 50.0))
        val first = background.rasterFor(strokes, setOf(1L), ViewportState(), 320, 240)
        val second = background.rasterFor(strokes, setOf(2L), ViewportState(), 320, 240)
        assertNotNull(second)
        assertNotSame("смена выделения обязана пересобрать фон", first, second)
    }

    @Test
    fun `rasterFor rebuilds when the viewport changes`() {
        val background = newBackground()
        val strokes = listOf(dot(1, 50.0, 50.0))
        val first = background.rasterFor(strokes, emptySet(), ViewportState(), 320, 240)
        val second = background.rasterFor(
            strokes,
            emptySet(),
            ViewportState(offsetX = 30.0, offsetY = 0.0, scale = 1.0),
            320,
            240
        )
        assertNotSame(first, second)
    }

    @Test
    fun `in-flight raster for an old key is not published under a new key`() {
        val dispatcher = QueuedDispatcher()
        val background = newBackground(dispatcher)
        val strokes = listOf(dot(1, 50.0, 50.0))
        val viewport = ViewportState()

        background.request(strokes, setOf(1L), viewport, 320, 240)
        // Пока первый рендер в очереди, приходит запрос с другим выделением (ключ сменился).
        background.request(strokes, setOf(2L), viewport, 320, 240)

        dispatcher.runNext() // завершился рендер СТАРОГО ключа
        assertNull(
            "готовый фон старого ключа нельзя отдавать под новым",
            background.cachedFor(strokes, setOf(2L), viewport, 320, 240)
        )

        dispatcher.runNext() // теперь собирается актуальный ключ
        assertNotNull(
            "после завершения актуальной сборки фон должен быть готов",
            background.cachedFor(strokes, setOf(2L), viewport, 320, 240)
        )
        assertNull(
            "кэш старого ключа уже сброшен",
            background.cachedFor(strokes, setOf(1L), viewport, 320, 240)
        )
    }

    @Test
    fun `rasterFor does not build for empty strokes`() {
        assertNull(newBackground().rasterFor(emptyList(), emptySet(), ViewportState(), 320, 240))
    }

    @Test
    fun `clear drops the raster and the next request rebuilds`() {
        val background = newBackground()
        val strokes = listOf(dot(1, 50.0, 50.0))
        val first = background.rasterFor(strokes, emptySet(), ViewportState(), 320, 240)
        background.clear()
        val second = background.rasterFor(strokes, emptySet(), ViewportState(), 320, 240)
        assertNotNull(second)
        assertNotSame("после конца жеста фон собирается заново", first, second)
    }

    @Test
    fun `raster excludes the selected stroke pixels`() {
        val background = newBackground()
        val keep = dot(1, 50.0, 50.0)
        val selected = dot(2, 150.0, 50.0)
        val raster = background.rasterFor(
            allStrokes = listOf(keep, selected),
            selectedIds = setOf(2L),
            viewport = ViewportState(),
            widthPx = 320,
            heightPx = 240
        )
        val bitmap = raster!!.image.asAndroidBitmap()
        assertTrue("невыделенный штрих должен быть в фоне", hasInk(bitmap, 50, 50))
        assertFalse("выделенный штрих не должен попадать в фон", hasInk(bitmap, 150, 50))
    }

    // --- растр выделения ---------------------------------------------------------------

    @Test
    fun `selection raster contains only selected strokes at their screen position`() {
        val background = newBackground()
        val keep = dot(1, 50.0, 50.0)
        val selected = dot(2, 150.0, 90.0)
        val raster = background.rasterFor(
            allStrokes = listOf(keep, selected),
            selectedIds = setOf(2L),
            viewport = ViewportState(),
            widthPx = 320,
            heightPx = 240
        )
        val selection = raster!!.selection
        assertNotNull("выделение должно собраться одним растром", selection)

        // Растр плотно обрезан по bounds выделения (+ запас на сглаживание).
        val expectedLeft = 150 - 5 - 4
        val expectedTop = 90 - 5 - 4
        assertEquals(expectedLeft, selection!!.left)
        assertEquals(expectedTop, selection.top)

        val bitmap = selection.image.asAndroidBitmap()
        // Штрих лежит внутри своего растра, невыделенного в нём быть не должно.
        assertTrue("выделенный штрих должен быть в растре", hasInk(bitmap, 150 - expectedLeft, 90 - expectedTop))
        assertFalse("невыделенного штриха в растре быть не должно", hasInk(bitmap, 50 - expectedLeft, 50 - expectedTop))
    }

    @Test
    fun `selection raster respects the viewport scale`() {
        val background = newBackground()
        val selected = dot(1, 100.0, 100.0)
        val raster = background.rasterFor(
            allStrokes = listOf(selected),
            selectedIds = setOf(1L),
            viewport = ViewportState(offsetX = 0.0, offsetY = 0.0, scale = 2.0),
            widthPx = 320,
            heightPx = 240
        )
        val selection = raster!!.selection!!
        // При scale=2 точка (100,100) попадает в экранные (200,200): пиксель растра — 1:1 экран.
        assertTrue(
            "выделение должно масштабироваться на экранные пиксели",
            hasInk(selection.image.asAndroidBitmap(), 200 - selection.left, 200 - selection.top)
        )
    }

    @Test
    fun `huge selection falls back to vector rendering`() {
        val background = newBackground()
        val huge = StrokeRealFixtures.withExplicitBounds(
            id = 9L,
            points = listOf(StrokePoint(0.0, 0.0, 0.5f)),
            brush = BrushFixtures.brush(BrushType.BALLPOINT),
            bounds = WorldBounds(0.0, 0.0, 10_000.0, 10_000.0)
        )
        val raster = background.rasterFor(
            allStrokes = listOf(huge),
            selectedIds = setOf(9L),
            viewport = ViewportState(),
            widthPx = 320,
            heightPx = 240
        )
        assertNotNull(raster)
        assertNull("слишком большое выделение не растеризуем — рисуем вектором", raster!!.selection)
    }

    // --- drawDraggedSelection: поверх фона ----------------------------------------------
    @Test
    fun `drawDraggedSelection draws only selected strokes at the drag offset`() {
        val bitmap = ImageBitmap(320, 240)
        val pathCache = StrokeGeometryCache()
        val selected = dot(1, 50.0, 50.0)
        val other = dot(2, 250.0, 50.0)
        val buffer = ArrayList<Stroke>()

        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(bitmap),
            Size(320f, 240f)
        ) {
            drawDraggedSelection(
                visibleStrokes = listOf(selected, other),
                selectedStrokeIds = setOf(1L),
                selectionDragDx = 100.0,
                selectionDragDy = 0.0,
                pathCache = pathCache,
                draggedStrokesBuffer = buffer
            )
        }

        val androidBitmap = bitmap.asAndroidBitmap()
        assertTrue("выделенный штрих рисуется со сдвигом", hasInk(androidBitmap, 150, 50))
        assertFalse("на старом месте штриха быть не должно", hasInk(androidBitmap, 50, 50))
        assertFalse("невыделенные штрихи рисует фон, а не этот проход", hasInk(androidBitmap, 250, 50))
    }

    @Test
    fun `drawDraggedSelection is a no-op without a selection`() {
        val bitmap = ImageBitmap(64, 64)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(bitmap),
            Size(64f, 64f)
        ) {
            drawDraggedSelection(
                visibleStrokes = listOf(dot(1, 30.0, 30.0)),
                selectedStrokeIds = emptySet(),
                selectionDragDx = 10.0,
                selectionDragDy = 10.0,
                pathCache = StrokeGeometryCache(),
                draggedStrokesBuffer = ArrayList()
            )
        }
        assertFalse(hasInk(bitmap.asAndroidBitmap(), 30, 30, radius = 4))
    }

    @Test
    fun offscreenPartOfSelectionCanBeDraggedIntoView() {
        val selection = newBackground().rasterFor(
            listOf(dot(1, 50.0, 50.0), dot(2, 250.0, 50.0)),
            setOf(1L, 2L), ViewportState(scale = 1.0), 200, 100
        )!!.selection!!
        assertTrue(hasInk(selection.image.asAndroidBitmap(), 250 - selection.left, 50 - selection.top))
    }

    @Test
    fun graceKeepsBuffersAliveUntilItsLastReaderReleasesThem() {
        val cache = newBackground()
        val viewport = ViewportState()
        val strokes = listOf(dot(1, 50.0, 50.0), dot(2, 150.0, 50.0))
        val first = cache.rasterFor(strokes, setOf(1L), viewport, 200, 100)!!
        val grace = ReleaseGrace()
        grace.capture(first, 1.0, 1.0, viewport, 200, 100, setOf(1L))
        cache.clear()
        val second = cache.rasterFor(strokes, setOf(2L), viewport, 200, 100)!!
        assertNotSame(first.image.asAndroidBitmap(), second.image.asAndroidBitmap())
        assertTrue(hasInk(grace.sceneImage!!.asAndroidBitmap(), 150, 50))
        grace.clear()
        cache.clear()
        val third = cache.rasterFor(strokes, setOf(2L), viewport, 200, 100)!!
        assertSame(first.image.asAndroidBitmap(), third.image.asAndroidBitmap())
        assertFalse(hasInk(third.image.asAndroidBitmap(), 150, 50))
    }

    @Test
    fun shrinkScalesCameraOffsetAndGeometryTogether() {
        val scene = newBackground().rasterFor(
            listOf(dot(1, 400.0, 200.0)), emptySet(),
            ViewportState(600.0, 300.0, 1.0), 4000, 4000
        )!!.image.asAndroidBitmap()
        assertEquals(2000, scene.width)
        assertTrue(hasInk(scene, 500, 250))
        assertFalse(hasInk(scene, 800, 400))
    }

    @Test
    fun fullySelectedBoardDoesNotAllocateAScreenSizedEmptyBackdrop() {
        val scene = newBackground().rasterFor(
            listOf(dot(1, 10.0, 20.0)), setOf(1L), ViewportState(), 2112, 1320
        )!!
        assertEquals(1, scene.image.width)
        assertEquals(1, scene.image.height)
        assertNotNull(scene.selection)
    }
}
