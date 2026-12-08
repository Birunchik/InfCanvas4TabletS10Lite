package com.infinitecanvas.board.presentation.canvas

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.renderer.drawCachedGeometry
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Растровый слой доски: битмап + мировые bounds, которые он покрывает. */
internal class RasterLod(
    val image: ImageBitmap,
    val bounds: WorldBounds
)

/**
 * Кэш растрового слоя для отдаления с **адаптивным разрешением** (mipmap) и
 * **фоновой генерацией**.
 *
 * При масштабе, когда вся/почти вся доска видна, отрисовка тысяч векторных штрихов
 * упирается в CPU (>90% тормозящих кадров). Вместо этого доска рендерится в битмап,
 * а на кадр рисуется один `drawImage`.
 *
 * Разрешение растёт вместе с зумом (`contentMax * scale`, квантованное вверх до
 * степени 2), чтобы на среднем зуме не «мылилось». Сборка растра идёт на фоновом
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
    private val generationDispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    // Собственный кэш геометрии: не трогает основной renderState.pathCache (LRU 1500),
    // чтобы массовая сборка пути при отдалении не вытесняла штрихи редактирования.
    // Используется только из фонового потока (одна генерация за раз — generationInFlight).
    private val pathCache = StrokeGeometryCache()

    private var cachedStrokes: List<Stroke>? = null
    private var cachedBounds: WorldBounds? = null
    private var cachedDim: Int = 0
    private var cached: RasterLod? = null

    // Тик для перерисовки после фоновой генерации (паттерн CanvasRenderState.activeTick).
    private val _version = mutableIntStateOf(0)
    val version: Int get() = _version.intValue

    private var generationInFlight = false

    fun rasterFor(strokes: List<Stroke>, scale: Double): RasterLod? {
        if (strokes.isEmpty()) {
            cachedStrokes = strokes
            cachedBounds = null
            cachedDim = 0
            cached = null
            return null
        }
        // contentBounds кэшируется вместе со списком (см. cachedBounds): не пересчитывать
        // O(n) на каждом кадре при попадании в кэш.
        val bounds = if (strokes === cachedStrokes && cachedBounds != null) {
            cachedBounds!!
        } else {
            contentBounds(strokes)
        }
        val neededDim = neededRasterDim(bounds, scale)
        if (strokes === cachedStrokes && cached != null && cachedDim >= neededDim) {
            return cached
        }
        maybeRegenerate(strokes, bounds, neededDim)
        return cached
    }

    private fun maybeRegenerate(strokes: List<Stroke>, bounds: WorldBounds, neededDim: Int) {
        if (generationInFlight) return
        generationInFlight = true
        scope.launch {
            try {
                val raster = withContext(generationDispatcher) {
                    renderRaster(strokes, bounds, neededDim)
                }
                // Вернулись на Main (scope = rememberCoroutineScope): публикуем и
                // сигналим перерисовку через version.
                generationInFlight = false
                cachedStrokes = strokes
                cachedBounds = bounds
                cachedDim = neededDim
                cached = raster
                _version.intValue++
            } catch (t: Throwable) {
                generationInFlight = false
            }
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
        // Квантуем вверх до степени 2 — пересборка только при ~2× приближении.
        var dim = MIN_RASTER_DIM
        while (dim < neededPx) dim = dim shl 1
        return dim.coerceAtMost(MAX_RASTER_DIM)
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
        val pxW = ceil(width / worldPerPixel).toInt().coerceAtLeast(1)
        val pxH = ceil(height / worldPerPixel).toInt().coerceAtLeast(1)

        val image = ImageBitmap(pxW, pxH)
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
                for (i in strokes.indices) {
                    drawCachedGeometry(pathCache.getOrBuild(strokes[i]))
                }
            }
        }
        return RasterLod(image, bounds)
    }

    private companion object {
        const val MIN_RASTER_DIM = 512
        // 4096px покрывает чётко до scale ≈ 0.3 (для доски ~12.5k мировых единиц —
        // это 3775 экранных px) и стоит ~41 МБ ARGB_8888; выше включается вектор.
        const val MAX_RASTER_DIM = 4096
    }
}
