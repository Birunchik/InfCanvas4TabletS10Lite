package com.infinitecanvas.board.domain.spatial

import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.model.BrushDefaults.HIGHLIGHTER_WIDTH_MULTIPLIER
import kotlin.math.sqrt

/**
 * Пространственный индекс Quadtree для быстрого поиска штрихов.
 *
 * **Мутабельный**: [insert] и [remove] обновляют дерево in-place, сохраняя
 * инвариант через обратный индекс `nodeById`.
 *
 * **Not thread-safe.** Все мутации и запросы должны выполняться на одном потоке
 * (Main). Контроллеры досок вызывают мутации синхронно из UI-операций, а
 * Canvas-отрисовка читает дерево в том же Main-thread draw pass.
 *
 * Root bounds фиксированы на ±[DEFAULT_HALF_SIZE]. Штрихи, нарисованные
 * за пределами этого диапазона, попадают в корневой узел и будут возвращаться
 * `query` только при пересечении root bounds — типичная доска укладывается внутрь.
 *
 * Штрих хранится в узле, который ПОЛНОСТЬЮ содержит его bounds; иначе остаётся
 * в родителе. query обязан обходить items родителя и детей, а не только листья.
 */
class Quadtree private constructor(
    private var root: Node,
    expectedSize: Int
) {
    companion object {
        // Ограничения узла: 8 элементов до деления, глубина 20. При большем числе
        // совпадающих bounds потомки не создаются — узел хранит все штрихи списком.
        private const val MAX_ITEMS_PER_NODE = 8
        private const val MAX_DEPTH = 20
        private const val DEFAULT_HALF_SIZE = 1_000_000.0

        fun build(strokes: List<Stroke>): Quadtree {
            val emptyRoot = Node(
                WorldBounds(
                    -DEFAULT_HALF_SIZE,
                    -DEFAULT_HALF_SIZE,
                    DEFAULT_HALF_SIZE,
                    DEFAULT_HALF_SIZE
                ),
                0
            )
            val tree = Quadtree(emptyRoot, strokes.size)
            for (i in strokes.indices) {
                tree.insert(strokes[i])
            }
            return tree
        }
    }

    /**
     * Обратный индекс: stroke.id → узел, где физически лежит штрих.
     * Обновляется при каждой вставке и каждом перераспределении при subdivide.
     */
    private val nodeById = HashMap<Long, Node>(expectedSize + expectedSize / 3 + 1)
    private val onRelocate: (Long, Node) -> Unit = { id, node -> nodeById[id] = node }

    /**
     * Индекс: stroke.id → текущие bounds штриха в дереве. Нужен [update], чтобы
     * понять, изменились ли bounds штриха, не обходя узлы. Поддерживается в [insert]
     * и [remove] синхронно с [nodeById].
     */
    private val idToBounds = HashMap<Long, WorldBounds>(expectedSize + expectedSize / 3 + 1)

    /**
     * Вставляет штрих в дерево.
     *
     * Штрих опускается по иерархии узлов до тех пор, пока полностью помещается в границы ребенка.
     * Если штрих перекрывает границы несколько квадрантов, он остается в текущем родителе.
     *
     * @param stroke Штрих для добавления в индекс.
     */
    fun insert(stroke: Stroke) {
        root.insert(stroke, onRelocate)
        idToBounds[stroke.id] = stroke.bounds
    }

    /**
     * Удаляет штрих по его уникальному идентификатору за O(1) благодаря обратному индексу [nodeById].
     *
     * Обратите внимание: узлы дерева при удалении не схлопываются обратно (no collapse),
     * поэтому структура остаётся раздробленной до полной пересборки дерева через [build].
     *
     * @param strokeId Идентификатор удаляемого штриха. Бездействует (no-op), если id отсутствует.
     */
    fun remove(strokeId: Long) {
        val node = nodeById.remove(strokeId) ?: return
        idToBounds.remove(strokeId)
        node.removeItem(strokeId)
    }

    /**
     * Заполняет [result] всем набором штрихов, чьи прямоугольные границы ([WorldBounds])
     * пересекаются с заданной областью [area].
     *
     * Используется в рендеринге для отсечения невидимых объектов (frustum culling).
     *
     * @param area Видимая область экрана в мировых координатах.
     * @param result Выходной буфер, который очищается и заполняется найденными штрихами (без аллокаций нового списка).
     */
    fun query(area: WorldBounds, result: MutableList<Stroke>) {
        result.clear()
        root.query(area, result)
    }

    /**
     * Приводит содержимое дерева в точное соответствие списку [strokes] с минимальной
     * работой (инкрементально), в отличие от полной пересборки [build]:
     *
     * - штрихи, чей id отсутствует в [strokes], удаляются;
     * - штрихи с новым id или изменившимися [Stroke.bounds] удаляются из старой
     *   позиции и вставляются заново;
     * - штрихи с тем же id и теми же bounds не трогаются — на undo/redo основная
     *   масса штрихов структурно общая и не меняется, что и даёт выигрыш.
     *
     * Результат эквивалентен [build]([strokes]): то же множество штрихов и та же
     * область поиска. Мутирует дерево in-place; как и [build], не потокобезопасно.
     *
     * @param strokes Новый полный список штрихов (id уникальны).
     */
    fun update(strokes: List<Stroke>) {
        val newById = HashMap<Long, Stroke>(strokes.size)
        for (i in strokes.indices) {
            val s = strokes[i]
            newById[s.id] = s
        }

        // 1. Собираем id штрихов, которых больше нет или чьи bounds изменились.
        //    Итерируем по снимку ключей, чтобы не мутировать map во время обхода.
        val idsToRemove = ArrayList<Long>()
        for (id in idToBounds.keys) {
            val updated = newById[id]
            if (updated == null || updated.bounds != idToBounds[id]) {
                idsToRemove.add(id)
            }
        }
        for (id in idsToRemove) {
            remove(id)
        }

        // 2. Вставляем новые и изменившиеся штрихи (уже удалённые из дерева выше).
        for (i in strokes.indices) {
            val s = strokes[i]
            if (idToBounds[s.id] != s.bounds) {
                insert(s)
            }
        }
    }

    /**
     * Возвращает ID штрихов, задетых круглой областью ластика в точке ([worldX], [worldY]).
     *
     * > [!IMPORTANT]
     * > Метод возвращает представление (view) на внутренний [hitIdsBuffer], который действителен
     * > только до следующего вызова [findHitStrokeIds]. Вызывающий код должен обработать результат
     * > синхронно в рамках текущего кадра.
     *
     * @param worldX Координата X центра ластика в мировом пространстве.
     * @param worldY Координата Y центра ластика в мировом пространстве.
     * @param eraserRadius Радиус ластика в мировых единицах.
     * @param candidatesBuffer Переиспользуемый буфер для временного списка кандидатов из Quadtree.
     * @param hitIdsBuffer Переиспользуемый буфер-множество для итоговых ID задетых штрихов.
     * @return Множество ID штрихов, задетых ластиком.
     */
    fun findHitStrokeIds(
        worldX: Double,
        worldY: Double,
        eraserRadius: Double,
        candidatesBuffer: MutableList<Stroke>,
        hitIdsBuffer: MutableSet<Long>
    ): Set<Long> {
        val maxHalfStrokePadding = 32.0 * HIGHLIGHTER_WIDTH_MULTIPLIER * 0.5
        val searchArea = WorldBounds.fromCenter(worldX, worldY, eraserRadius + maxHalfStrokePadding)

        candidatesBuffer.clear()
        root.query(searchArea, candidatesBuffer)

        hitIdsBuffer.clear()
        if (candidatesBuffer.isEmpty()) return emptySet()

        for (i in candidatesBuffer.indices) {
            val stroke = candidatesBuffer[i]
            if (isStrokeHitByCircle(stroke, worldX, worldY, eraserRadius)) {
                hitIdsBuffer.add(stroke.id)
            }
        }
        return hitIdsBuffer
    }

    // Ширины приближённо повторяют рендерер (с запасом). Проверяем расстояние до
    // отрезков, а не точек: между сэмплами штрих может быть длинным и прямым.
    private fun isStrokeHitByCircle(
        stroke: Stroke,
        cx: Double,
        cy: Double,
        radius: Double
    ): Boolean {
        val pts = stroke.points
        if (pts.isEmpty()) return false

        val visualHalfWidth = when (stroke.brush.type) {
            BrushType.HIGHLIGHTER -> stroke.brush.baseSize * HIGHLIGHTER_WIDTH_MULTIPLIER * 0.5
            BrushType.BALLPOINT -> stroke.brush.baseSize * 0.5
        }
        val hitThreshold = radius + visualHalfWidth

        if (pts.size == 1) {
            return hypotFast(pts[0].x - cx, pts[0].y - cy) <= hitThreshold
        }

        for (i in 1 until pts.size) {
            val p0 = pts[i - 1]
            val p1 = pts[i]
            if (distancePointToSegment(cx, cy, p0.x, p0.y, p1.x, p1.y) <= hitThreshold) {
                return true
            }
        }
        return false
    }

    private fun distancePointToSegment(
        px: Double,
        py: Double,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double
    ): Double {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-9) {
            return hypotFast(px - x1, py - y1)
        }
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0.0, 1.0)
        val projX = x1 + t * dx
        val projY = y1 + t * dy
        return hypotFast(px - projX, py - projY)
    }

    private class Node(
        val bounds: WorldBounds,
        val depth: Int
    ) {
        private val items = ArrayList<Stroke>(MAX_ITEMS_PER_NODE)
        private var children: Array<Node>? = null

        /**
         * Вставляет штрих и обновляет [onRelocate] для самого штриха и всех
         * перемещённых при subdivide items. Возвращаемое значение не используется
         * вызывающим — актуальный узел доступен через [onRelocate].
         */
        fun insert(stroke: Stroke, onRelocate: (Long, Node) -> Unit) {
            var node = this
            while (true) {
                val kids = node.children ?: break
                val childIndex = node.getChildIndex(stroke.bounds)
                if (childIndex == -1) break
                node = kids[childIndex]
            }

            // В ребёнка пускаем только при полном contains; иначе штрих остаётся
            // здесь — иначе query потеряет его на границе квадрантов.
            node.items.add(stroke)
            onRelocate(stroke.id, node)

            if (node.children == null && node.items.size > MAX_ITEMS_PER_NODE && node.depth < MAX_DEPTH) {
                node.subdivide(onRelocate)
            }
        }

        fun removeItem(strokeId: Long) {
            items.removeAll { it.id == strokeId }
        }

        fun query(area: WorldBounds, result: MutableList<Stroke>) {
            if (!bounds.intersects(area)) return

            for (i in items.indices) {
                val item = items[i]
                if (item.bounds.intersects(area)) {
                    result.add(item)
                }
            }

            val kids = children ?: return
            for (i in kids.indices) {
                kids[i].query(area, result)
            }
        }

        // children публикуется до перекладывания: insert рекурсивно может снова
        // subdivide, и getChildIndex должен видеть уже созданных детей.
        private fun subdivide(onRelocate: (Long, Node) -> Unit) {
            val cx = bounds.centerX
            val cy = bounds.centerY
            val nextDepth = depth + 1
            val kids = arrayOf(
                Node(WorldBounds(bounds.minX, bounds.minY, cx, cy), nextDepth),
                Node(WorldBounds(cx, bounds.minY, bounds.maxX, cy), nextDepth),
                Node(WorldBounds(bounds.minX, cy, cx, bounds.maxY), nextDepth),
                Node(WorldBounds(cx, cy, bounds.maxX, bounds.maxY), nextDepth)
            )
            children = kids

            var i = 0
            while (i < items.size) {
                val item = items[i]
                val childIndex = getChildIndex(item.bounds)
                if (childIndex != -1) {
                    items.removeAt(i)
                    kids[childIndex].insert(item, onRelocate)
                } else {
                    i++
                }
            }
        }

        private fun getChildIndex(itemBounds: WorldBounds): Int {
            val kids = children ?: return -1
            // The top-left child's far corner is the split point. Prefer
            // left/top on equality, as in the original inclusive search.
            val split = kids[0].bounds
            val column = if (itemBounds.maxX <= split.maxX) 0 else 1
            val row = if (itemBounds.maxY <= split.maxY) 0 else 2
            val index = row + column
            return if (kids[index].bounds.contains(itemBounds)) index else -1
        }
    }
}

private fun hypotFast(dx: Double, dy: Double): Double = sqrt(dx * dx + dy * dy)
