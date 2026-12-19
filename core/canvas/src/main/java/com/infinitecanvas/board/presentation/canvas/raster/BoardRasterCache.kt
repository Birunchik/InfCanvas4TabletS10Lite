package com.infinitecanvas.board.presentation.canvas.raster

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
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.renderer.drawCachedGeometry
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Растровый слой доски: битмап + мировые bounds, которые он покрывает. */
internal class RasterLod(
    val image: ImageBitmap,
    val bounds: WorldBounds,
    /** Исходный Bitmap — для переиспользования буфера при следующей сборке. */
    internal val bitmap: Bitmap
)

/**
 * Кэш растрового слоя для отдаления с **адаптивным разрешением** (mipmap) и
 * **фоновой генерацией**.
 *
 * Когда контент ещё влезает в разумное разрешение ([canRasterize]), отрисовка тысяч
 * векторных штрихов упирается в CPU. Вместо этого доска рендерится в битмап, а на кадр
 * рисуется один `drawImage`. Порог — не фиксированный scale, а качество/стоимость:
 * на промежуточном зуме (~0.4) вектор уже стоит 70+ мс на кадр.
 *
 * Разрешение растёт вместе с зумом (`contentMax * scale`), чтобы на среднем зуме не «мылилось». Сборка растра идёт на фоновом
 * [generationDispatcher], а публикация результата — на Main (scope), с тиком [version],
 * который Canvas читает в draw-фазе, чтобы перерисоваться. Пока растр собирается,
 * [rasterFor] отдаёт текущий (возможно более грубый или null) растр — кадр не
 * блокируется сборкой тысяч Path.
 *
 * Инвалидация — по ссылке на список штрихов: PersistentList меняет instance при любой
 * мутации, поэтому при панорамировании битмап просто переиспользуется.
 */
internal class BoardRasterCache(
    private val scope: CoroutineScope,
    private val generationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val pool: RasterBitmapPool = RasterBitmapPool(),
    private val pathCache: StrokeGeometryCache = StrokeGeometryCache()
) {

    private var cachedStrokes: List<Stroke>? = null
    private var appendTarget: List<Stroke>? = null
    val prefixSize get() = cachedStrokes?.size ?: 0

    fun prefixFor(strokes: List<Stroke>): RasterLod? = if (appendTarget === strokes) cached else null
    private var cachedDim: Int = 0
    private var cached: RasterLod? = null

    // Bounds набора кэшируются отдельно от растра: решение «можно ли растеризовать»
    // принимается и до того, как растр собран (draw-фаза/эффект), и не должно быть O(n)
    // на кадр.
    private var boundsStrokes: List<Stroke>? = null
    private var boundsValue: WorldBounds? = null

    // Тик для перерисовки после фоновой генерации (паттерн CanvasRenderState.activeTick).
    private val _version = mutableIntStateOf(0)
    val version: Int get() = _version.intValue

    private var inFlight: RegenRequest? = null

    fun preparing(strokes: List<Stroke>) = desired?.strokes === strokes && inFlight != null

    // При A → B → A первый запрос снова актуален. Результат сборки публикуется,
    // только если за время рендера запрос не сменился — иначе старый битмап занял бы
    // место актуального (а из эффекта повторный request уже не придёт).
    private var desired: RegenRequest? = null

    // Последний запрос, пришедший во время сборки. Не теряется: после завершения
    // текущей сборки он запускается сразу.
    private var pending: RegenRequest? = null

    private class RegenRequest(
        val strokes: List<Stroke>,
        val bounds: WorldBounds,
        val neededDim: Int
    ) {
        fun sameAs(other: List<Stroke>, otherDim: Int): Boolean =
            strokes === other && neededDim == otherDim
    }

    /**
     * Запускает пересборку LOD-растра, если она нужна для этого набора штрихов и масштаба.
     *
     * **Только из эффекта, не из draw-фазы.** Пока идёт жест, вызывать не нужно: эффект
     * сам ждёт `isViewportTransforming = false`, чтобы не собирать тысячи Path на каждый
     * кадр зума.
     */
    fun request(strokes: List<Stroke>, scale: Double) {
        if (strokes.isEmpty()) return clear()
        val bounds = contentBoundsFor(strokes)
        val neededDim = neededRasterDim(bounds, scale)
        // New highlighters belong underneath existing ink, so they cannot be overlaid.
        val old = cachedStrokes
        appendTarget = if (old != null && strokes.size > old.size &&
            (old.size until strokes.size).none { strokes[it].brush.type == BrushType.HIGHLIGHTER } &&
            old.indices.all { strokes[it] === old[it] }
        ) strokes else null
        if (strokes === cachedStrokes && cached != null && cachedDim >= neededDim) {
            // Уже есть подходящий растр: всё, что собирается/ждёт в очереди, устарело
            // (например, undo вернул набор, для которого растр был собран раньше).
            desired = null
            pending = null
            return
        }
        if (inFlight?.sameAs(strokes, neededDim) == true) {
            desired = inFlight
            // Ровно этот запрос уже собирается — второй не нужен.
            pending = null
            return
        }
        pending = RegenRequest(strokes, bounds, neededDim)
        desired = pending
        startPendingIfIdle()
    }

    /**
     * Чистое чтение кэша для draw-фазы: возвращает растр, только если он собран для
     * **того же** набора штрихов. Разрешение может быть меньше идеального (идёт зум) —
     * растр просто масштабируется на GPU; это дешевле, чем векторный кадр.
     *
     * Для нового набора возвращает `null`: старый битмап показывал бы штрихи на прежних
     * местах («призрак» после драга/undo/стирания).
     */
    fun cachedFor(strokes: List<Stroke>): RasterLod? {
        if (strokes.isEmpty()) return null
        return if (strokes === cachedStrokes) cached else null
    }

    /** Пара «запросить + прочитать» для тестов и одноразовых сценариев (не для draw-фазы). */
    fun rasterFor(strokes: List<Stroke>, scale: Double, allowRegen: Boolean = true): RasterLod? {
        if (allowRegen) request(strokes, scale)
        return cachedFor(strokes)
    }

    /** Освобождает растр (например, когда включился экранный растр). */
    fun clear(resetBounds: Boolean = true) {
        if (resetBounds) {
            boundsStrokes = null
            boundsValue = null
        }
        if (cached == null && desired == null && pending == null) return
        cached?.let { pool.retire(it.bitmap) }
        desired = null
        pending = null
        cached = null
        cachedStrokes = null
        appendTarget = null
        cachedDim = 0
        _version.intValue++
    }

    /**
     * Стоит ли включать растровый слой при текущем масштабе.
     *
     * Решение — по «стоимости» и качеству, а не по жёсткому `scale < 0.3`:
     * растр включается, пока весь контент помещается в [MAX_RASTER_DIM] с небольшим
     * запасом (≤ [RASTER_MAX_OVERSCALE]). Тогда пан/зум — это один `drawImage`,
     * а штрихи не «мылятся» сильнее допустимого.
     *
     * Замер (SM-X400, доска «10», contentMax ≈ 8700): при `scale=0.365–0.411` и
     * ~1100–1500 видимых штрихах векторная ветка давала пан p50 73 мс / 71 % jank,
     * а растр (LOD 3179–3580 px, 1:1) — 15 мс / 5 % jank. Порог 1.15 покрывает эту
     * доску примерно до `scale≈0.54`.
     *
     * За пределами этого диапазона используются тайлы.
     */
    fun canRasterize(strokes: List<Stroke>, scale: Double): Boolean {
        return strokes.isNotEmpty() && scale <= maxOverviewScale(strokes)
    }

    fun maxOverviewScale(strokes: List<Stroke>): Double {
        if (strokes.isEmpty()) return 0.0
        val bounds = contentBoundsFor(strokes)
        return MAX_RASTER_DIM * RASTER_MAX_OVERSCALE / max(bounds.width, bounds.height)
    }

    private fun contentBoundsFor(strokes: List<Stroke>): WorldBounds {
        if (boundsStrokes === strokes && boundsValue != null) return boundsValue!!
        val bounds = contentBounds(strokes)
        boundsStrokes = strokes
        boundsValue = bounds
        return bounds
    }

    private fun startPendingIfIdle() {
        if (inFlight != null) return
        val request = pending ?: return
        pending = null
        inFlight = request

        scope.launch {
            val start = System.nanoTime()
            var raster: RasterLod? = null
            try {
                raster = pool.whenAvailable {
                    withContext(generationDispatcher) {
                        renderRaster(request.strokes, request.bounds, request.neededDim)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RasterBitmapPool.BudgetBusy) {
                // A large previous LOD and a drag snapshot may leave too little
                // space for the replacement. Drop the old LOD and retry once.
                if (desired === request && cached != null) {
                    cached?.let { pool.retire(it.bitmap) }
                    cached = null
                    cachedStrokes = null
                    appendTarget = null
                    pending = request
                    _version.intValue++
                }
            } catch (t: Throwable) {
                // Кадр не ломаем: остаёмся на векторе, следующий request попробует снова.
                raster = null
            } finally {
                inFlight = null
            }

            // Публикуем только если это всё ещё актуальное состояние. Устаревший
            // (другой ключ, undo, очистка) растр не подходит кадру и только занимает память.
            pool.record(start, raster != null && request === desired)
            if (raster != null) {
                if (request === desired) {
                    val old = cached?.bitmap
                    cachedStrokes = request.strokes
                    appendTarget = null
                    cachedDim = request.neededDim
                    raster.bitmap.prepareToDraw()
                    cached = raster
                    if (old != null) pool.retire(old)
                    _version.intValue++
                } else {
                    // Пока собирали, состояние сменилось — буфер можно отдать в пул.
                    pool.release(raster.bitmap)
                }
            }
            startPendingIfIdle()
        }
    }

    internal fun contentBounds(strokes: List<Stroke>): WorldBounds {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in strokes.indices) {
            val b = strokes[i].bounds
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
        }
        return WorldBounds(minX, minY, maxX, maxY)
    }

    // Минимальная длинная сторона растра в пикселях, при которой контент занимает
    // на экране не меньше одного растра-пикселя на экранный пиксель (нет «мыла»).
    internal fun neededRasterDim(bounds: WorldBounds, scale: Double): Int {
        val contentMax = max(bounds.width, bounds.height)
        val neededPx = (contentMax * scale).toInt().coerceAtLeast(MIN_RASTER_DIM)
        // Без квантования: растр должен быть ровно «1 пиксель растра на экранный пиксель».
        // Любой запас (раньше — степень 2, потом шаг 256) превращался в даунскейл при
        // отрисовке и делал сцену мыльнее, чем та же сцена в 1:1 при жесте. Пересборка
        // после жеста всё равно одна (дебаунс по isViewportTransforming), так что цена та же.
        return neededPx.coerceIn(MIN_RASTER_DIM, MAX_RASTER_DIM)
    }

    internal fun renderRaster(
        strokes: List<Stroke>,
        bounds: WorldBounds,
        maxDimPx: Int
    ): RasterLod {
        val width = bounds.width.coerceAtLeast(1.0)
        val height = bounds.height.coerceAtLeast(1.0)
        // Мировых единиц на пиксель: длинная сторона контента укладывается в maxDimPx.
        val worldPerPixel = max(width, height) / maxDimPx
        val pxW = ceil(width / worldPerPixel).toInt().coerceIn(1, maxDimPx)
        val pxH = ceil(height / worldPerPixel).toInt().coerceIn(1, maxDimPx)

        val bitmap = pool.acquire(pxW, pxH)
        try {
            bitmap.eraseColor(0)
            val image = bitmap.asImageBitmap()
            val canvas = Canvas(image)
            val drawScope = CanvasDrawScope()
            drawScope.draw(
                Density(1f),
                LayoutDirection.Ltr,
                canvas,
                Size(pxW.toFloat(), pxH.toFloat())
            ) {
                // world → растровые пиксели: сначала масштаб, затем сдвиг к левому-верхнему
                // углу контента. Порядок важен: scale∘translate даёт (world - min) * pixelScale.
                withTransform({
                    scale(1f / worldPerPixel.toFloat(), 1f / worldPerPixel.toFloat(), pivot = Offset.Zero)
                    translate(-bounds.minX.toFloat(), -bounds.minY.toFloat())
                }) {
                    // Порядок как в векторной ветке: highlighter'ы первыми (под остальными).
                    for (i in strokes.indices) {
                        if (strokes[i].brush.type != BrushType.HIGHLIGHTER) continue
                        drawCachedGeometry(pathCache.getOrBuild(strokes[i]))
                    }
                    for (i in strokes.indices) {
                        if (strokes[i].brush.type == BrushType.HIGHLIGHTER) continue
                        drawCachedGeometry(pathCache.getOrBuild(strokes[i]))
                    }
                }
            }
            return RasterLod(image, bounds, bitmap)
        } catch (failure: Throwable) {
            pool.release(bitmap)
            throw failure
        }
    }

    private companion object {
        const val MIN_RASTER_DIM = 512
        // 4096px — компромисс памяти (64 МиБ ARGB для квадратного контента) и чёткости.
        const val MAX_RASTER_DIM = 4096
        // Запас на «почти влезает»: до 15 % даунскейла растр всё ещё лучше вектора по цене
        // кадра. Для доски contentMax≈8700 это покрывает масштабы примерно до 0.54.
        const val RASTER_MAX_OVERSCALE = 1.15
    }
}

