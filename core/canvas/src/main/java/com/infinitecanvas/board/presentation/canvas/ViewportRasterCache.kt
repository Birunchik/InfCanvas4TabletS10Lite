package com.infinitecanvas.board.presentation.canvas

import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache

import android.graphics.Bitmap
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.renderer.drawCachedGeometry
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Растр видимой области: экранные пиксели 1:1 и мир, который они покрывают. */
internal class ViewportRaster(
    val image: ImageBitmap,
    val worldBounds: WorldBounds,
    /** Масштаб, при котором собирался растр (для проверки «тот же зум»). */
    val scale: Double,
    /** Исходный Bitmap — для переиспользования буфера при следующей сборке. */
    internal val bitmap: Bitmap
)

/**
 * Экранный растровый кэш для случая, когда мировой LOD уже не влезает по качеству
 * (большая доска / зум 0.55–0.95).
 *
 * Рендерит **видимую область + запас** в экранных пикселях 1:1. На пане битмап
 * сдвигается, а вскрывшиеся полосы рисуются вектором (см. `ViewportRasterRenderer`),
 * поэтому нет ни пустых краёв, ни полной векторной перерисовки. После пана/зума
 * собирается новый растр.
 *
 * API разделено по фазе кадра: [request] — из эффекта, [cachedFor] — чистое чтение
 * для draw. Поколение защищает от публикации устаревшего растра.
 */
internal class ViewportRasterCache(
    private val scope: CoroutineScope,
    private val generationDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val pathCache = StrokeGeometryCache(MAX_GEOMETRY_ENTRIES)

    private var cached: ViewportRaster? = null
    private var cachedStrokes: List<Stroke>? = null

    // Переиспользование битмапов: при пане растр пересобирается часто, и аллокация
    // нового Bitmap на каждую сборку раздувала GPU-кэш текстурами (PSS до 433 МБ).
    // Держим до двух свободных буферов; «отставленный» — предыдущий показанный растр,
    // его нельзя затирать сразу (кадр мог ещё рисоваться).
    private val freeBitmaps = ArrayDeque<Bitmap>()
    private var retiredBitmap: Bitmap? = null

    private var building = false
    private var pending: Request? = null
    private var generation = 0

    private val _version = mutableIntStateOf(0)
    val version: Int get() = _version.intValue

    private class Request(
        val strokes: List<Stroke>,
        val viewport: ViewportState,
        val widthPx: Int,
        val heightPx: Int
    )

    /**
     * Запрашивает растр, покрывающий текущую видимую область с запасом.
     *
     * **Только из эффекта.** Если готовый растр того же масштаба уже покрывает
     * видимую область, запрос — no-op (важно для пана внутри запаса).
     */
    fun request(
        strokes: List<Stroke>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ) {
        if (strokes.isEmpty() || widthPx <= 0 || heightPx <= 0) {
            clear()
            return
        }
        if (isCovered(strokes, viewport, widthPx, heightPx)) return

        pending = Request(strokes, viewport, widthPx, heightPx)
        generation++
        startIfIdle()
    }

    /** Чистое чтение для draw-фазы: растр для этого списка штрихов или `null`. */
    fun cachedFor(strokes: List<Stroke>): ViewportRaster? {
        if (strokes.isEmpty()) return null
        return if (strokes === cachedStrokes) cached else null
    }

    /** Есть ли уже запрошенная сборка (не плодим новые запросы на каждый кадр зума). */
    fun hasPendingWork(): Boolean = building || pending != null

    /** Тот же ли масштаб, что у готового растра (панорамирование — да, зум — нет). */
    fun matchesScale(scale: Double): Boolean {
        val raster = cached ?: return false
        return abs(scale / raster.scale - 1.0) <= SCALE_MATCH_EPS
    }

    /**
     * Можно ли рисовать готовый растр при этом масштабе (во время pinch он временно
     * масштабируется GPU; после жеста собирается новый).
     */
    fun isUsableAtScale(scale: Double): Boolean {
        val raster = cached ?: return false
        return abs(scale / raster.scale - 1.0) <= MAX_SCALE_RATIO_FOR_REUSE
    }

    fun clear() {
        if (cached == null && cachedStrokes == null && pending == null && !building &&
            freeBitmaps.isEmpty() && retiredBitmap == null
        ) {
            return
        }
        generation++
        cached = null
        cachedStrokes = null
        pending = null
        // Вышли из экранного режима — не держим десятки мегабайт «на будущее».
        freeBitmaps.clear()
        retiredBitmap = null
        _version.intValue++
    }

    private fun isCovered(
        strokes: List<Stroke>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ): Boolean {
        val raster = cached ?: return false
        if (strokes !== cachedStrokes) return false
        if (!matchesScale(viewport.scale)) return false
        val visible = viewport.worldBoundsOf(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        return contains(raster.worldBounds, visible)
    }

    private fun startIfIdle() {
        if (building) return
        val request = pending ?: return
        pending = null
        val token = generation
        building = true

        scope.launch {
            var raster: ViewportRaster? = null
            try {
                raster = withContext(generationDispatcher) { render(request) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                raster = null
            } finally {
                building = false
            }

            if (raster != null) {
                if (token == generation) {
                    val old = cached?.bitmap
                    cached = raster
                    cachedStrokes = request.strokes
                    // Предыдущий буфер становится свободным только через поколение:
                    // текущий кадр мог ещё рисовать его в момент публикации.
                    retiredBitmap?.let { if (it !== old) addFree(it) }
                    retiredBitmap = old
                    _version.intValue++
                } else {
                    addFree(raster.bitmap)
                }
            }
            startIfIdle()
        }
    }

    private fun render(request: Request): ViewportRaster {
        val scale = request.viewport.scale
        val visible = request.viewport.worldBoundsOf(
            0f,
            0f,
            request.widthPx.toFloat(),
            request.heightPx.toFloat()
        )
        val marginX = request.widthPx * MARGIN_FRACTION / scale
        val marginY = request.heightPx * MARGIN_FRACTION / scale
        val worldRect = WorldBounds(
            minX = visible.minX - marginX,
            minY = visible.minY - marginY,
            maxX = visible.maxX + marginX,
            maxY = visible.maxY + marginY
        )

        var pxW = ceil(worldRect.width * scale).toInt().coerceAtLeast(1)
        var pxH = ceil(worldRect.height * scale).toInt().coerceAtLeast(1)
        var shrink = 1.0
        val pixels = pxW.toLong() * pxH.toLong()
        if (pixels > MAX_RASTER_PIXELS) {
            shrink = sqrt(MAX_RASTER_PIXELS.toDouble() / pixels.toDouble())
            pxW = (pxW * shrink).toInt().coerceAtLeast(1)
            pxH = (pxH * shrink).toInt().coerceAtLeast(1)
        }
        val pixelScale = scale * shrink

        val bitmap = obtainBitmap(pxW, pxH)
        bitmap.eraseColor(0)
        val image = bitmap.asImageBitmap()
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(image),
            Size(pxW.toFloat(), pxH.toFloat())
        ) {
            // world → пиксели растра: (world - rect.min) * scale * shrink.
            // offset сюда не входит: растр задан мировым прямоугольником, а не экраном.
            withTransform({
                translate(
                    (-worldRect.minX * pixelScale).toFloat(),
                    (-worldRect.minY * pixelScale).toFloat()
                )
                scale(pixelScale.toFloat(), pixelScale.toFloat(), pivot = Offset.Zero)
            }) {
                // Тот же порядок, что и в векторной ветке: сначала highlighter'ы
                // (они полупрозрачные и лежат под остальными), затем обычные штрихи.
                for (i in request.strokes.indices) {
                    val stroke = request.strokes[i]
                    if (stroke.brush.type != BrushType.HIGHLIGHTER) continue
                    if (!intersects(stroke.bounds, worldRect)) continue
                    drawCachedGeometry(pathCache.getOrBuild(stroke))
                }
                for (i in request.strokes.indices) {
                    val stroke = request.strokes[i]
                    if (stroke.brush.type == BrushType.HIGHLIGHTER) continue
                    if (!intersects(stroke.bounds, worldRect)) continue
                    drawCachedGeometry(pathCache.getOrBuild(stroke))
                }
            }
        }
        return ViewportRaster(image, worldRect, scale, bitmap)
    }

    private fun obtainBitmap(width: Int, height: Int): Bitmap {
        val iterator = freeBitmaps.iterator()
        while (iterator.hasNext()) {
            val candidate = iterator.next()
            if (candidate.width == width && candidate.height == height) {
                iterator.remove()
                return candidate
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private fun addFree(bitmap: Bitmap) {
        if (freeBitmaps.size >= MAX_FREE_BITMAPS) return
        if (freeBitmaps.any { it === bitmap }) return
        freeBitmaps.addLast(bitmap)
    }

    /** Для тестов: сколько битмапов удерживает кэш (cached + retired + free). */
    internal fun pooledBitmapCountForTest(): Int =
        freeBitmaps.size + (if (retiredBitmap != null) 1 else 0) + (if (cached != null) 1 else 0)

    private fun contains(outer: WorldBounds, inner: WorldBounds): Boolean =
        outer.minX <= inner.minX + CONTAINS_EPS &&
            outer.minY <= inner.minY + CONTAINS_EPS &&
            outer.maxX >= inner.maxX - CONTAINS_EPS &&
            outer.maxY >= inner.maxY - CONTAINS_EPS

    private fun intersects(bounds: WorldBounds, rect: WorldBounds): Boolean {
        if (bounds.maxX < rect.minX || bounds.minX > rect.maxX) return false
        if (bounds.maxY < rect.minY || bounds.minY > rect.maxY) return false
        return true
    }

    private companion object {
        // Запас по краям: панорамирование внутри него не требует пересборки.
        const val MARGIN_FRACTION = 0.25
        const val MAX_RASTER_PIXELS = 8_000_000L
        const val MAX_GEOMETRY_ENTRIES = 4096
        const val SCALE_MATCH_EPS = 1e-6
        // На время pinch старый растр можно тянуть до 8×: это мыло в движении,
        // но после остановки растр пересобирается 1:1. Иначе на 1–3× снова вектор,
        // и B-зум даёт p90 80+ мс.
        const val MAX_SCALE_RATIO_FOR_REUSE = 8.0
        const val CONTAINS_EPS = 0.5
        // cached + retired + один свободный: больше трёх буферов не нужно.
        const val MAX_FREE_BITMAPS = 1
    }
}
