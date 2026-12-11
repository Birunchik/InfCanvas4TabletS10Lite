package com.infinitecanvas.board.presentation.canvas

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.renderer.forEachUncoveredRect
import com.infinitecanvas.board.testing.BrushFixtures
import com.infinitecanvas.board.testing.StrokeRealFixtures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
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
 * Экранный растровый кэш (ViewportRasterCache) и раскладка полос вокруг него.
 *
 * Ключевые инварианты: растр покрывает видимую область с запасом; пан внутри запаса
 * не пересобирает; при выходе за запас — пересобирает; сменился набор штрихов — старый
 * растр не отдаётся.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ViewportRasterCacheTest {

    private fun newCache() = ViewportRasterCache(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        generationDispatcher = Dispatchers.Unconfined
    )

    private fun dot(id: Long, x: Double, y: Double): Stroke = StrokeRealFixtures.withExplicitBounds(
        id = id,
        points = listOf(StrokePoint(x, y, 0.5f)),
        brush = BrushFixtures.brush(BrushType.BALLPOINT),
        bounds = WorldBounds(x - 5.0, y - 5.0, x + 5.0, y + 5.0)
    )

    private fun hasInk(bitmap: Bitmap, cx: Int, cy: Int, radius: Int = 6): Boolean {
        for (y in (cy - radius)..(cy + radius)) {
            if (y < 0 || y >= bitmap.height) continue
            for (x in (cx - radius)..(cx + radius)) {
                if (x < 0 || x >= bitmap.width) continue
                if (bitmap.getPixel(x, y) ushr 24 != 0) return true
            }
        }
        return false
    }

    @Test
    fun `raster covers viewport with margin and contains ink`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 160.0, 120.0))

        cache.request(strokes, ViewportState(), widthPx = 320, heightPx = 240)
        val raster = cache.cachedFor(strokes)
        assertNotNull(raster)

        // Запас 25 % с каждой стороны: мир [-80..400] x [-60..300], пиксели 480x360.
        assertEquals(480, raster!!.image.width)
        assertEquals(360, raster.image.height)
        assertEquals(-80.0, raster.worldBounds.minX, 1e-6)
        assertEquals(-60.0, raster.worldBounds.minY, 1e-6)

        // Точка (160,120) в растре — (160+80, 120+60).
        assertTrue(hasInk(raster.image.asAndroidBitmap(), 240, 180))
    }

    @Test
    fun `raster mapping does not depend on viewport offset`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 500.0, 400.0))
        // Видимая область мира: [400..720] x [300..540]; запас 80/60 → растр с (320,220).
        cache.request(
            strokes,
            ViewportState(offsetX = -400.0, offsetY = -300.0, scale = 1.0),
            widthPx = 320,
            heightPx = 240
        )
        val raster = cache.cachedFor(strokes)!!
        assertEquals(320.0, raster.worldBounds.minX, 1e-6)
        assertEquals(240.0, raster.worldBounds.minY, 1e-6)
        // Точка мира (500,400) в растре: (500-320, 400-240) = (180,160).
        assertTrue(
            "смещение вьюпорта не должно сдвигать содержимое растра",
            hasInk(raster.image.asAndroidBitmap(), 180, 160)
        )
    }

    @Test
    fun `pan inside margin reuses raster and beyond margin rebuilds`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 160.0, 120.0))
        cache.request(strokes, ViewportState(), 320, 240)
        val first = cache.cachedFor(strokes)

        // Сдвиг на 50 px меньше запаса (80 px) — пересборки нет.
        cache.request(
            strokes,
            ViewportState(offsetX = -50.0, offsetY = 0.0, scale = 1.0),
            320,
            240
        )
        assertSame("пан внутри запаса не должен пересобирать растр", first, cache.cachedFor(strokes))

        // Сдвиг на 400 px — видимая область вышла за растр.
        cache.request(
            strokes,
            ViewportState(offsetX = -400.0, offsetY = 0.0, scale = 1.0),
            320,
            240
        )
        assertNotNull(cache.cachedFor(strokes))
        assertTrue(
            "после выхода за запас растр должен быть новым",
            first !== cache.cachedFor(strokes)
        )
    }

    @Test
    fun `changed stroke list invalidates the cached raster`() {
        val cache = newCache()
        val before = listOf(dot(1, 160.0, 120.0))
        cache.request(before, ViewportState(), 320, 240)
        assertNotNull(cache.cachedFor(before))

        val after = listOf(dot(1, 160.0, 120.0), dot(2, 60.0, 60.0))
        cache.request(after, ViewportState(), 320, 240)
        assertNotNull("новый список должен получить свой растр", cache.cachedFor(after))
        assertNull("старый растр нельзя отдавать новому списку", cache.cachedFor(before))
    }

    @Test
    fun `bitmap buffers are reused instead of allocated on every rebuild`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 160.0, 120.0))
        val bitmaps = ArrayList<Bitmap>()
        // Каждый сдвиг больше запаса (80 px) — новая сборка.
        for (offset in listOf(0.0, -400.0, -800.0, -1200.0)) {
            cache.request(
                strokes,
                ViewportState(offsetX = offset, offsetY = 0.0, scale = 1.0),
                320,
                240
            )
            bitmaps.add(cache.cachedFor(strokes)!!.bitmap)
        }
        assertSame(
            "четвёртая сборка должна переиспользовать буфер первой",
            bitmaps[0],
            bitmaps[3]
        )
        assertTrue(
            "кэш не должен удерживать больше трёх битмапов, было ${cache.pooledBitmapCountForTest()}",
            cache.pooledBitmapCountForTest() <= 3
        )
    }

    @Test
    fun `scale matching and usability`() {
        val cache = newCache()
        val strokes = listOf(dot(1, 50.0, 50.0))
        cache.request(strokes, ViewportState(scale = 1.0), 320, 240)

        assertTrue(cache.matchesScale(1.0))
        assertTrue(!cache.matchesScale(1.2))
        assertTrue("во время pinch растр тянется и сильнее", cache.isUsableAtScale(3.0))
        assertTrue("за пределами 8x — вектор", !cache.isUsableAtScale(10.0))
    }

    @Test
    fun `uncovered strips are the four margins around the raster`() {
        val strips = ArrayList<Rect>()
        forEachUncoveredRect(Rect(100f, 50f, 220f, 190f), 320f, 240f) { l, t, r, b ->
            strips.add(Rect(l, t, r, b))
        }
        assertEquals(
            listOf(
                Rect(0f, 0f, 100f, 240f),
                Rect(220f, 0f, 320f, 240f),
                Rect(100f, 0f, 220f, 50f),
                Rect(100f, 190f, 220f, 240f)
            ),
            strips
        )
    }

    @Test
    fun `raster covering the screen has no strips`() {
        val strips = ArrayList<Rect>()
        forEachUncoveredRect(Rect(-1f, -1f, 321f, 241f), 320f, 240f) { l, t, r, b ->
            strips.add(Rect(l, t, r, b))
        }
        assertTrue("весь экран покрыт — полос нет", strips.isEmpty())
    }
}
