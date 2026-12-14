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
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.InfiniteCanvasView
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.renderer.drawCachedGeometry
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Выделение, отрисованное один раз в экранных пикселях 1:1.
 *
 * [left]/[top] — экранная позиция левого верхнего пикселя растра в момент сборки
 * (целые: дробную часть уже учли в transform'е рендера), поэтому при отрисовке растр
 * просто сдвигается на смещение драга в тех же пикселях.
 */
internal class SelectionRaster(
    val image: ImageBitmap,
    val left: Int,
    val top: Int
)

/** Готовый фон перетаскивания: пиксели экрана 1:1 и мир, который они покрывают. */
internal class DragBackground(
    /** Видимая сцена БЕЗ выделенных штрихов (сетка/фото рисуются отдельно). */
    val image: ImageBitmap,
    val worldBounds: WorldBounds,
    /** Выделение одним битмапом; `null` — не влезло по размеру, рисуем вектором. */
    val selection: SelectionRaster?,
    private val buffers: DragBuffers? = null
) {
    // Main-only owners: the drag cache and, temporarily, ReleaseGrace.
    private var owners = 1
    fun retain() { owners++ }
    fun release() {
        check(owners > 0)
        if (--owners == 0) buffers?.retire()
    }
}

internal class DragBuffers(private val pool: RasterBitmapPool) {
    private val images = ArrayList<Bitmap>(2)

    fun create(width: Int, height: Int): ImageBitmap {
        val bitmap = pool.acquire(width, height)
        images.add(bitmap)
        bitmap.eraseColor(0)
        return bitmap.asImageBitmap()
    }

    fun retire() = images.forEach(pool::retire)
    fun discard() = images.forEach(pool::release)
}

/**
 * Фон и выделение при перетаскивании выделения.
 *
 * Зачем: замер на SM-X400 (60 Гц) показал кадр 121 мс и 96.6 % jank при драге выделения —
 * `InfiniteCanvasView` в этот момент отключал растровый слой и рисовал доску целиком
 * вектором. Сейчас за жест собираются **два** растра:
 *  - сцена без выделения (чтобы «призрака» на старом месте не было);
 *  - само выделение (крупное выделение — это сотни `drawPath`, они и давали draw/render
 *    по 6–10 мс на кадр).
 *
 * На кадр остаётся два `drawImage` и оверлеи. Оба растра рисуются с тем же
 * world→screen преобразованием, что и Canvas, поэтому 1:1 и без мыла.
 *
 * Кэш валиден весь жест: viewport во время драга не меняется, состав — тоже.
 * Наружу отдаётся `null`, пока растр не готов, — вызывающий код падает обратно на
 * векторную отрисовку (кадр не пустой).
 *
 * API разделено по фазе кадра: [request] запускает сборку и вызывается только из эффектов,
 * [cachedFor] — чистое чтение для draw-фазы. Это важно: draw может выполниться несколько
 * раз, и запуск генерации/сброс кэша из него сделал бы поведение непредсказуемым.
 */
internal class SelectionDragBackground(
    private val scope: CoroutineScope,
    private val generationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val pool: RasterBitmapPool = RasterBitmapPool(),
    private val pathCache: StrokeGeometryCache = StrokeGeometryCache(MAX_GEOMETRY_ENTRIES)
) {

    private var cached: DragBackground? = null
        set(value) {
            field?.release()
            field = value
        }
    private var rendering = false

    // Растёт при каждом изменении ключа запроса и при сбросе. Результат «в полёте»
    // публикуется только для своего поколения: иначе фон, собранный для старого
    // вьюпорта/выделения, мог бы быть принят за актуальный.
    private var generation = 0
    private var active = false

    // Актуальный запрос. Ссылки, а не только счётчики: после завершения устаревшего
    // рендера нужно уметь запустить сборку уже для нового ключа.
    private var requestStrokes: List<Stroke>? = null
    private var requestSelectedIds: Set<Long>? = null
    private var requestViewport: ViewportState? = null
    private var requestWidthPx = -1
    private var requestHeightPx = -1
    private var requestFingerprint = 0L

    private val _version = mutableIntStateOf(0)
    val version: Int get() = _version.intValue

    /**
     * Запускает (при необходимости) сборку фона и растра выделения.
     *
     * **Только из эффекта/жеста, не из draw-фазы.** При смене ключа инкрементит
     * [generation], поэтому результат предыдущей, ещё не законченной сборки не будет
     * опубликован под новым ключом.
     */
    fun request(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ) {
        if (widthPx <= 0 || heightPx <= 0 || allStrokes.isEmpty()) {
            clear()
            return
        }
        active = true

        val fingerprint = selectionFingerprint(selectedIds)
        if (!matchesRequest(allStrokes, selectedIds, viewport, widthPx, heightPx, fingerprint)) {
            rememberRequest(allStrokes, selectedIds, fingerprint, viewport, widthPx, heightPx)
            cached = null
            generation++
        }
        if (cached == null) startGeneration()
    }

    /**
     * Готовый фон для этого ключа или `null`, пока он не собран.
     *
     * Чистое чтение: ничего не запускает и не сбрасывает — безопасно для draw-фазы.
     */
    fun cachedFor(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ): DragBackground? {
        if (widthPx <= 0 || heightPx <= 0 || allStrokes.isEmpty()) return null
        val fingerprint = if (requestSelectedIds === selectedIds) requestFingerprint
            else selectionFingerprint(selectedIds)
        return if (matchesRequest(allStrokes, selectedIds, viewport, widthPx, heightPx, fingerprint)) {
            cached
        } else {
            null
        }
    }

    /**
     * Удобная пара «запросить + прочитать» для тестов и одноразовых сценариев.
     * В draw-фазе использовать нельзя (запускает генерацию) — там нужен [cachedFor].
     */
    fun rasterFor(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ): DragBackground? {
        request(allStrokes, selectedIds, viewport, widthPx, heightPx)
        return cachedFor(allStrokes, selectedIds, viewport, widthPx, heightPx)
    }

    private fun matchesRequest(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int,
        fingerprint: Long
    ): Boolean = requestStrokes === allStrokes &&
        requestWidthPx == widthPx &&
        requestHeightPx == heightPx &&
        requestViewport?.scale == viewport.scale &&
        requestViewport?.offsetX == viewport.offsetX &&
        requestViewport?.offsetY == viewport.offsetY &&
        requestSelectedIds?.size == selectedIds.size &&
        requestFingerprint == fingerprint

    /** Сбрасывает фон: жест закончился (кэш геометрии при этом остаётся тёплым). */
    fun clear() {
        if (!active && cached == null && requestStrokes == null) return
        active = false
        generation++
        cached = null
        requestStrokes = null
        requestSelectedIds = null
        requestViewport = null
        requestWidthPx = -1
        requestHeightPx = -1
        requestFingerprint = 0L
    }

    private fun rememberRequest(
        allStrokes: List<Stroke>,
        selectedIds: Set<Long>,
        fingerprint: Long,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int
    ) {
        requestStrokes = allStrokes
        requestSelectedIds = selectedIds
        requestFingerprint = fingerprint
        requestViewport = viewport
        requestWidthPx = widthPx
        requestHeightPx = heightPx
    }

    private fun startGeneration() {
        if (rendering) return
        val strokes = requestStrokes ?: return
        val selectedIds = requestSelectedIds ?: return
        val viewport = requestViewport ?: return
        val widthPx = requestWidthPx
        val heightPx = requestHeightPx
        val token = generation
        rendering = true

        scope.launch {
            val start = System.nanoTime()
            var raster: DragBackground? = null
            try {
                raster = withContext(generationDispatcher) {
                    // Фильтрация и сборка — на фоновом потоке: в draw-фазе остаётся только
                    // проверка ключа, без аллокации списка штрихов.
                    val worldBounds = viewport.worldBoundsOf(
                        leftPx = 0f,
                        topPx = 0f,
                        rightPx = widthPx.toFloat(),
                        bottomPx = heightPx.toFloat()
                    )
                    val baseStrokes = visibleStrokesFor(strokes, selectedIds, worldBounds)
                    val selectedStrokes = selectedStrokesFor(strokes, selectedIds)
                    val buffers = DragBuffers(pool)
                    try {
                        val scene = renderScene(baseStrokes, viewport, widthPx, heightPx, buffers)
                        val selection = renderSelection(selectedStrokes, viewport, buffers)
                        DragBackground(scene, worldBounds, selection, buffers)
                    } catch (failure: Throwable) {
                        buffers.discard()
                        throw failure
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                // Кадр не ломаем: вызывающий упадёт на векторную отрисовку.
                raster = null
            } finally {
                rendering = false
            }

            val accepted = active && token == generation && raster != null
            pool.record(start, accepted)
            if (!accepted) raster?.release()
            if (!active) return@launch

            if (raster != null && token == generation) {
                cached = raster
                _version.intValue++
            } else if (token != generation) {
                // Пока собирался старый ключ, пришёл новый запрос — собираем его.
                startGeneration()
            } else if (token == generation) {
                // Сборка не удалась: не оставляем кэш «мёртвым» до конца жеста.
                delay(FAILED_GENERATION_RETRY_MS)
                if (active && token == generation && cached == null) startGeneration()
            }
        }
    }

    private fun renderScene(
        strokes: List<Stroke>,
        viewport: ViewportState,
        widthPx: Int,
        heightPx: Int,
        buffers: DragBuffers
    ): ImageBitmap {
        // Обычно растр ровно по размеру экрана (1 пиксель растра = 1 пиксель экрана).
        // Кап — страховка от гигантских поверхностей; тогда растр чуть растягивается.
        if (strokes.isEmpty()) return buffers.create(1, 1)
        val shrink = rasterShrink(widthPx, heightPx)
        val pxW = max(1, (widthPx * shrink).roundToInt())
        val pxH = max(1, (heightPx * shrink).roundToInt())

        val image = buffers.create(pxW, pxH)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(image),
            Size(pxW.toFloat(), pxH.toFloat())
        ) {
            // world → экранные пиксели (те же формулы, что ViewportState.worldToScreen*),
            // затем — сжатие в растр, если сработал кап по размеру.
            withTransform({
                translate(viewport.offsetX.toFloat() * shrink, viewport.offsetY.toFloat() * shrink)
                scale(
                    scaleX = viewport.scale.toFloat(),
                    scaleY = viewport.scale.toFloat(),
                    pivot = Offset.Zero
                )
                if (shrink != 1f) {
                    scale(scaleX = shrink, scaleY = shrink, pivot = Offset.Zero)
                }
            }) {
                // Порядок как в векторной ветке: highlighter'ы первыми.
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
        return image
    }

    /**
     * Выделение в отдельный битмап: его экранные границы, 1:1 по пикселям.
     *
     * `null`, если выделение не влезает в лимит (тогда рисуем вектором — это дороже, но
     * корректно; гигантские выделения выигрывают от растра всё равно меньше, чем памятью).
     */
    private fun renderSelection(
        strokes: List<Stroke>, viewport: ViewportState, buffers: DragBuffers
    ): SelectionRaster? {
        if (strokes.isEmpty()) return null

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

        val scale = viewport.scale
        // Экранный прямоугольник выделения + запас под сглаживание кромок штриха.
        val left = floor(minX * scale + viewport.offsetX).toInt() - SELECTION_PADDING_PX
        val top = floor(minY * scale + viewport.offsetY).toInt() - SELECTION_PADDING_PX
        val right = ceil(maxX * scale + viewport.offsetX).toInt() + SELECTION_PADDING_PX
        val bottom = ceil(maxY * scale + viewport.offsetY).toInt() + SELECTION_PADDING_PX
        val pxW = right - left
        val pxH = bottom - top
        if (pxW <= 0 || pxH <= 0) return null
        if (pxW > MAX_SELECTION_DIM || pxH > MAX_SELECTION_DIM) return null
        if (pxW.toLong() * pxH.toLong() > MAX_SELECTION_PIXELS) return null

        val image = buffers.create(pxW, pxH)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(image),
            Size(pxW.toFloat(), pxH.toFloat())
        ) {
            // Растр ставим так, чтобы его пиксель (0,0) совпал с экранной точкой (left, top):
            // дробную часть позиции учитывает transform, поэтому при нулевом сдвиге драга
            // пиксели выделения совпадают со сценой один в один.
            withTransform({
                translate(
                    viewport.offsetX.toFloat() - left,
                    viewport.offsetY.toFloat() - top
                )
                scale(
                    scaleX = viewport.scale.toFloat(),
                    scaleY = viewport.scale.toFloat(),
                    pivot = Offset.Zero
                )
            }) {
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
        return SelectionRaster(image, left, top)
    }

    private fun rasterShrink(widthPx: Int, heightPx: Int): Float {
        val longest = max(widthPx, heightPx)
        return minOf(
            1f, MAX_RASTER_DIM.toFloat() / longest,
            kotlin.math.sqrt(MAX_SELECTION_PIXELS.toFloat() / widthPx / heightPx)
        )
    }

    private companion object {
        // Длинная сторона фона в пикселях. Экран 2112×1320 проходит без сжатия;
        // кап защищает от гигантских поверхностей на нестандартных конфигурациях.
        const val MAX_RASTER_DIM = 4096

        // Лимит собственного кэша геометрии: плотная доска при отдалении даёт 3–4 тыс.
        // видимых штрихов, кадрового лимита 1500 не хватило бы на повторный драг.
        const val MAX_GEOMETRY_ENTRIES = 4096

        // Растр выделения: запас на сглаживание кромок и лимиты поверхности.
        const val SELECTION_PADDING_PX = 4
        const val MAX_SELECTION_DIM = 4096
        const val MAX_SELECTION_PIXELS = 4_000_000L

        // Неудачная сборка не должна блокировать кэш до конца жеста: пробуем ещё раз
        // чуть позже (каждый кадр повторять дорого и бессмысленно).
        const val FAILED_GENERATION_RETRY_MS = 500L
    }
}

/**
 * Штрихи, которые попадут в фон жеста: видимые в [worldRect] и **не** выделенные.
 *
 * Чистая функция (без Compose и Android) — на ней держится юнит-тест «выделенное не попадает
 * в фон», а вызывается она один раз за жест, а не на кадр.
 */
internal fun visibleStrokesFor(
    strokes: List<Stroke>,
    excludedIds: Set<Long>,
    worldRect: WorldBounds
): List<Stroke> {
    val result = ArrayList<Stroke>(strokes.size.coerceAtMost(MAX_VISIBLE_PREFETCH))
    for (i in strokes.indices) {
        val stroke = strokes[i]
        if (stroke.id in excludedIds) continue
        if (!strokeIntersects(stroke, worldRect)) continue
        result.add(stroke)
    }
    return result
}

// A drag may bring initially invisible strokes into view. renderSelection caps the full bounds.
internal fun selectedStrokesFor(strokes: List<Stroke>, selectedIds: Set<Long>): List<Stroke> =
    strokes.filter { it.id in selectedIds }

private fun strokeIntersects(stroke: Stroke, worldRect: WorldBounds): Boolean {
    val bounds = stroke.bounds
    if (bounds.maxX < worldRect.minX || bounds.minX > worldRect.maxX) return false
    if (bounds.maxY < worldRect.minY || bounds.minY > worldRect.maxY) return false
    return true
}

// Предразмер буфера: на плотной доске видимых штрихов тысячи, но не десятки тысяч.
private const val MAX_VISIBLE_PREFETCH = 1024

internal fun selectionFingerprint(ids: Set<Long>): Long {
    var hash = 1469598103934665603L
    var count = 0
    for (id in ids) {
        hash = (hash xor id) * 1099511628211L
        count++
    }
    return hash * 31 + count
}

/** Видимый прямоугольник мира по размеру холста (те же формулы, что во View). */
internal fun ViewportState.worldBoundsOf(
    leftPx: Float,
    topPx: Float,
    rightPx: Float,
    bottomPx: Float
): WorldBounds = WorldBounds(
    minX = screenToWorldX(leftPx),
    minY = screenToWorldY(topPx),
    maxX = screenToWorldX(rightPx),
    maxY = screenToWorldY(bottomPx)
)
