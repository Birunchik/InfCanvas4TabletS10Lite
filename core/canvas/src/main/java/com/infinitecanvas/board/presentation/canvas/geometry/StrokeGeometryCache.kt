package com.infinitecanvas.board.presentation.canvas.geometry

import androidx.annotation.VisibleForTesting
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds

// 1500 записей — компромисс: при сильном зуме в кадр попадают тысячи штрихов,
// и маленький LRU заставлял бы перестраивать Path прямо в draw-фазе.
private const val MAX_GEOMETRY_CACHE_ENTRIES = 1500

internal class CachedStrokeGeometry(
    // Исходные bounds штриха — ключ валидности кэша. У highlighter'а `bounds` расширен
    // (effectiveBounds = stroke.bounds ± pad), поэтому сравнивать по `bounds` нельзя:
    // запись никогда не совпадала бы с stroke.bounds, и кэш промахивался бы каждый кадр.
    val sourceBounds: WorldBounds,
    val bounds: WorldBounds,
    val path: Path,
    val color: Color,
    val isHighlighter: Boolean = false,
    val strokeWidth: Float = 0f,
    val singleDotCenter: Offset? = null,
    val singleDotRadius: Float = 0f,
    val brushType: BrushType? = null,
    // Предвычисленные для highlighter данные (иначе Rect/Color аллоцировались бы на
    // каждый кадр в drawCachedGeometry — нарушение инварианта «без аллокаций в draw-фазе»).
    val layerBounds: Rect? = null,
    val opaqueColor: Color? = null
)

/**
 * Кэш геометрии по id штриха. Валидность проверяется по bounds, а не по id:
 * bounds меняются при драге и undo, и запись с несовпавшими bounds обязана пересобраться,
 * иначе на экране остался бы старый путь.
 */
internal class StrokeGeometryCache(
    // Лимит записей: основной кэш кадра — константа, фоновая сборка растра может держать
    // больше путей (на плотной доске видимых штрихов бывает 3–4 тыс., и LRU на 1500
    // заставлял бы пересобирать всю геометрию на каждый жест).
    private val maxEntries: Int = MAX_GEOMETRY_CACHE_ENTRIES
) {
    private val cache = object : LinkedHashMap<Long, CachedStrokeGeometry>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CachedStrokeGeometry>?): Boolean {
            return size > maxEntries
        }
    }

    fun getOrBuild(stroke: Stroke): CachedStrokeGeometry {
        val existing = cache[stroke.id]
        if (existing != null && existing.sourceBounds == stroke.bounds) {
            return existing
        }

        val built = buildGeometry(stroke, Path())
        cache[stroke.id] = built
        return built
    }

    fun removeStrokes(ids: Set<Long>) {
        if (ids.isEmpty()) return
        for (id in ids) {
            cache.remove(id)
        }
    }

    fun shiftCachedStrokes(ids: Set<Long>, dx: Double, dy: Double) {
        if (ids.isEmpty() || (dx == 0.0 && dy == 0.0)) return
        // Мутируем Path in-place: translate дешевле пересборки, но смещение применяется ровно один раз
        // за коммит — повторный вызов с тем же dx сдвинет путь ещё раз.
        val offset = Offset(dx.toFloat(), dy.toFloat())

        for (id in ids) {
            val existing = cache[id] ?: continue
            val shiftedSourceBounds = shiftBounds(existing.sourceBounds, dx, dy)
            val shiftedBounds = shiftBounds(existing.bounds, dx, dy)
            val shiftedDot = existing.singleDotCenter?.plus(offset)

            if (shiftedDot == null) {
                existing.path.translate(offset)
            }

            cache[id] = CachedStrokeGeometry(
                sourceBounds = shiftedSourceBounds,
                bounds = shiftedBounds,
                path = existing.path,
                color = existing.color,
                isHighlighter = existing.isHighlighter,
                strokeWidth = existing.strokeWidth,
                singleDotCenter = shiftedDot,
                singleDotRadius = existing.singleDotRadius,
                brushType = existing.brushType,
                layerBounds = existing.layerBounds?.translate(offset),
                opaqueColor = existing.opaqueColor
            )
        }
    }

    private fun shiftBounds(b: WorldBounds, dx: Double, dy: Double) = WorldBounds(
        minX = b.minX + dx,
        minY = b.minY + dy,
        maxX = b.maxX + dx,
        maxY = b.maxY + dy
    )

    @VisibleForTesting
    internal fun cachedIdsSnapshot(): Set<Long> = cache.keys.toSet()
}
