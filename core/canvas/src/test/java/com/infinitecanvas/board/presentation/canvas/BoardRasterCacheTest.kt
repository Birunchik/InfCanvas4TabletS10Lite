package com.infinitecanvas.board.presentation.canvas

import androidx.compose.ui.graphics.asAndroidBitmap
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.raster.BoardRasterCache
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Тесты растрового LOD-слоя (BoardRasterCache.kt).
 *
 * Синхронные части (contentBounds / neededRasterDim / renderRaster) тестируются напрямую,
 * асинхронная генерация — через rasterFor (пустой список возвращает null без сайд-эффектов).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BoardRasterCacheTest {

    /** Диспетчер, который выполняет задачи только по [runNext]: нужен, чтобы запрос
     *  пришёл в тот момент, когда предыдущая сборка ещё «в полёте». */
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

    private fun newCache(dispatcher: CoroutineDispatcher = Dispatchers.Unconfined) =
        BoardRasterCache(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            generationDispatcher = dispatcher
        )

    private fun dot(id: Long, x: Double, y: Double, bounds: WorldBounds): Stroke =
        StrokeRealFixtures.withExplicitBounds(
            id = id,
            points = listOf(StrokePoint(x, y, 0.5f)),
            brush = BrushFixtures.brush(BrushType.BALLPOINT),
            bounds = bounds
        )

    @Test
    fun `rasterFor empty strokes returns null`() {
        assertNull(newCache().rasterFor(emptyList(), 0.14))
    }

    @Test
    fun `contentBounds returns union of stroke bounds`() {
        val cache = newCache()
        val strokes = listOf(
            dot(1, 0.0, 0.0, WorldBounds(-10.0, -10.0, 100.0, 100.0)),
            dot(2, 50.0, 50.0, WorldBounds(50.0, -20.0, 200.0, 300.0))
        )
        val bounds = cache.contentBounds(strokes)
        assertEquals(-10.0, bounds.minX, 1e-3)
        assertEquals(-20.0, bounds.minY, 1e-3)
        assertEquals(200.0, bounds.maxX, 1e-3)
        assertEquals(300.0, bounds.maxY, 1e-3)
    }

    @Test
    fun `neededRasterDim grows with zoom`() {
        val cache = newCache()
        val bounds = WorldBounds(0.0, 0.0, 10_000.0, 10_000.0)
        val far = cache.neededRasterDim(bounds, 0.1)
        val near = cache.neededRasterDim(bounds, 0.3)
        assertTrue("при приближении разрешение растёт: $far → $near", near > far)
    }

    @Test
    fun `neededRasterDim is bounded by max dimension`() {
        val cache = newCache()
        val huge = WorldBounds(0.0, 0.0, 1_000_000.0, 1_000_000.0)
        assertTrue("кап разрешения: было ${cache.neededRasterDim(huge, 0.5)}",
            cache.neededRasterDim(huge, 0.5) <= 4096)
    }

    @Test
    fun `renderRaster produces bounded bitmap`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100_000.0, 100_000.0)))
        val bounds = cache.contentBounds(strokes)
        val raster = cache.renderRaster(strokes, bounds, 1024)
        assertTrue("длинная сторона ≤ 1024, было ${raster.image.width}", raster.image.width <= 1024)
        assertTrue("длинная сторона ≤ 1024, было ${raster.image.height}", raster.image.height <= 1024)
    }

    @Test
    fun `renderRaster renders stroke content`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 50.0, 50.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        val bounds = cache.contentBounds(strokes)
        val raster = cache.renderRaster(strokes, bounds, 512)
        val bmp = raster.image.asAndroidBitmap()
        var hasContent = false
        outer@ for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                if (bmp.getPixel(x, y) ushr 24 != 0) {
                    hasContent = true
                    break@outer
                }
            }
        }
        assertTrue("растр должен содержать отрисованный штрих", hasContent)
    }

    @Test
    fun `cachedFor never starts generation`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))

        // Чистое чтение: сколько ни читай, растр не появится, пока не позовут request/rasterFor.
        assertNull(cache.cachedFor(strokes))
        assertNull(cache.cachedFor(strokes))
        assertNotNull(cache.rasterFor(strokes, 0.14, allowRegen = true))
        assertNotNull("после request чтение отдаёт готовый растр", cache.cachedFor(strokes))
    }

    @Test
    fun `canRasterize is quality-driven, not a fixed scale threshold`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 10_000.0, 10_000.0)))

        // 10k * 0.365 = 3650 px: растр влезает в 4096 с запасом — пан не должен идти вектором.
        assertTrue("промежуточный зум должен использовать растр", cache.canRasterize(strokes, 0.365))
        // 10k * 1.0 = 10 000 px: растр был бы мыльным — рисуем вектором.
        assertFalse("при 100% растр не нужен", cache.canRasterize(strokes, 1.0))
        assertFalse("пустая доска — вектор", cache.canRasterize(emptyList(), 0.5))
    }

    @Test
    fun `world LOD reuses a bitmap buffer of the same size`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 10_000.0, 10_000.0)))

        val first = cache.rasterFor(strokes, 0.14, allowRegen = true)!!
        // Другой масштаб → другой размер; при этом старый буфер уходит в пул.
        cache.rasterFor(strokes, 0.30, allowRegen = true)
        // Новый набор штрихов заставляет пересобрать растр того же размера — буфер
        // должен взяться из пула, а не создаться заново.
        val otherStrokes = listOf(dot(2, 100.0, 100.0, WorldBounds(0.0, 0.0, 10_000.0, 10_000.0)))
        val again = cache.rasterFor(otherStrokes, 0.14, allowRegen = true)!!

        assertSame(
            "буфер того же размера должен переиспользоваться",
            first.bitmap,
            again.bitmap
        )
    }

    @Test
    fun `rasterFor allowRegen false defers generation`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        // Пока идёт жест (allowRegen=false), растр не собирается.
        assertNull(cache.rasterFor(strokes, 0.14, allowRegen = false))
        assertNull(cache.rasterFor(strokes, 0.14, allowRegen = false))
    }

    @Test
    fun `rasterFor allowRegen true generates raster and allows cached read`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        cache.rasterFor(strokes, 0.14, allowRegen = true)
        // С Unconfined-диспетчером генерация выполняется синхронно — растр уже доступен.
        assertNotNull(cache.rasterFor(strokes, 0.14, allowRegen = false))
    }

    @Test
    fun `rasterFor returns null for a changed stroke list instead of a stale raster`() {
        val cache = newCache()
        val before = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        assertNotNull(cache.rasterFor(before, 0.14, allowRegen = true))

        // Драг/undo прислали новый список (те же id, но другие bounds) — старый битмап
        // показал бы штрихи на прежних местах, это и был «призрак» на старом месте.
        val after = listOf(dot(1, 500.0, 500.0, WorldBounds(500.0, 500.0, 600.0, 600.0)))
        assertNull(
            "старый растр не должен отдаваться для изменившегося набора",
            cache.rasterFor(after, 0.14, allowRegen = false)
        )
    }

    @Test
    fun `request that arrives during generation is not lost`() {
        val dispatcher = QueuedDispatcher()
        val cache = newCache(dispatcher)
        val before = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        val after = listOf(dot(1, 500.0, 500.0, WorldBounds(500.0, 500.0, 600.0, 600.0)))

        cache.request(before, 0.14)
        // Пока собирается старый набор, приходит новый (undo/драг/стирание).
        cache.request(after, 0.14)

        dispatcher.runNext() // завершилась сборка СТАРОГО набора
        assertNull("устаревший растр не должен публиковаться", cache.cachedFor(before))

        dispatcher.runNext() // без этого новый набор остался бы без растра навсегда
        assertNotNull(
            "запрос, пришедший во время сборки, обязан быть обработан",
            cache.cachedFor(after)
        )
    }

    @Test
    fun `request matching the cached set invalidates an in-flight rebuild`() {
        val dispatcher = QueuedDispatcher()
        val cache = newCache(dispatcher)
        val first = listOf(dot(1, 0.0, 0.0, WorldBounds(0.0, 0.0, 100.0, 100.0)))
        val second = listOf(dot(1, 500.0, 500.0, WorldBounds(500.0, 500.0, 600.0, 600.0)))

        cache.request(first, 0.14)
        dispatcher.runNext() // first уже в кэше
        assertNotNull(cache.cachedFor(first))

        cache.request(second, 0.14) // пошла сборка second
        cache.request(first, 0.14)  // undo: снова нужен first, он уже есть

        dispatcher.runNext() // second достроился, но уже устарел
        assertNotNull("актуальный first должен остаться в кэше", cache.cachedFor(first))
        assertNull("устаревший second не должен вытеснить актуальный first", cache.cachedFor(second))
    }

    @Test
    fun returningToInFlightRequestPublishesIt() {
        val dispatcher = QueuedDispatcher()
        val cache = newCache(dispatcher)
        val a = listOf(dot(1, 50.0, 50.0, WorldBounds(0.0, 0.0, 1000.0, 1000.0)))
        cache.request(a, 1.0)
        cache.request(a, 2.0)
        cache.request(a, 1.0)
        dispatcher.runNext()
        assertNotNull(cache.cachedFor(a))
    }

    @Test
    fun onlyAppendedOrdinaryInkMayOverlayExistingRaster() {
        val dispatcher = QueuedDispatcher()
        val cache = newCache(dispatcher)
        val a = dot(1, 50.0, 50.0, WorldBounds(0.0, 0.0, 100.0, 100.0))
        val b = a.copy(id = 2L)
        val first = listOf(a)
        cache.request(first, 1.0)
        dispatcher.runNext()
        val added = listOf(a, b)
        cache.request(added, 1.0)
        assertSame(cache.cachedFor(first), cache.prefixFor(added))
        assertEquals(1, cache.prefixSize)
        val marker = listOf(a, b.copy(brush = BrushFixtures.brush(BrushType.HIGHLIGHTER)))
        cache.request(marker, 1.0)
        assertNull(cache.prefixFor(marker))
        val moved = listOf(a.translated(10.0, 20.0), b)
        cache.request(moved, 1.0)
        assertNull(cache.prefixFor(moved))
    }

    @Test
    fun retainedWorldRasterSurvivesTileExcursionDuringZoom() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val coordinator = RasterCoordinator(scope, Dispatchers.Unconfined)
        val strokes = listOf(dot(1, 50.0, 50.0, WorldBounds(0.0, 0.0, 6000.0, 1000.0)))
        val tree = com.infinitecanvas.board.domain.spatial.Quadtree.build(strokes)
        val size = androidx.compose.ui.unit.IntSize(400, 200)
        coordinator.world.request(strokes, 0.2)
        val original = coordinator.world.cachedFor(strokes)
        assertNotNull(original)
        coordinator.request(RasterMode.TILES, strokes, tree,
            com.infinitecanvas.board.domain.model.ViewportState(scale = 1.0), size, true)
        assertSame(original, coordinator.world.cachedFor(strokes))
    }
}
