package com.infinitecanvas.board.domain.spatial

import com.google.common.truth.Truth.assertThat
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.WorldBounds
import org.junit.Test

class QuadtreeTest {

    private fun stroke(id: Long, vararg pts: Pair<Double, Double>): Stroke =
        Stroke.create(
            id = id,
            points = pts.map { StrokePoint(x = it.first, y = it.second, pressure = 0.5f) },
            brush = Brush()
        )

    private fun queryAll(tree: Quadtree, area: WorldBounds): List<Stroke> {
        val result = ArrayList<Stroke>()
        tree.query(area, result)
        return result
    }

    @Test
    fun `subdivided tree matches inclusive scan across axes and parent boundaries`() {
        val strokes = List(625) { i ->
            val x = (i % 25 - 12) * 100.0
            val y = (i / 25 - 12) * 100.0
            val radius = if (i % 3 == 0) 0.0 else 10.0
            stroke(i.toLong(), x to y).copy(bounds = WorldBounds.fromCenter(x, y, radius))
        }
        val tree = Quadtree.build(strokes)
        val remaining = strokes.filter { it.id % 5 != 0L }
        strokes.filter { it.id % 5 == 0L }.forEach { tree.remove(it.id) }
        for (x in -12..12) for (y in -12..12) {
            val area = WorldBounds.fromCenter(x * 100.0, y * 100.0, 90.0)
            assertThat(queryAll(tree, area).map { it.id })
                .containsExactlyElementsIn(remaining.filter { it.bounds.intersects(area) }.map { it.id })
        }
    }

    @Test
    fun `empty tree query returns nothing`() {
        val tree = Quadtree.build(emptyList())

        val result = queryAll(tree, WorldBounds(-100.0, -100.0, 100.0, 100.0))

        assertThat(result).isEmpty()
    }

    @Test
    fun `insert then query with intersecting area returns stroke`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0, 10.0 to 10.0)))

        val result = queryAll(tree, WorldBounds(0.0, 0.0, 5.0, 5.0))

        assertThat(result.map { it.id }).containsExactly(1L)
    }

    @Test
    fun `query with disjoint area returns nothing`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0)))

        val result = queryAll(tree, WorldBounds(1000.0, 1000.0, 2000.0, 2000.0))

        assertThat(result).isEmpty()
    }

    @Test
    fun `remove deletes stroke from query results`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0), stroke(2L, 50.0 to 50.0)))

        tree.remove(1L)

        val result = queryAll(tree, WorldBounds(-100.0, -100.0, 100.0, 100.0))
        assertThat(result.map { it.id }).containsExactly(2L)
    }

    @Test
    fun `remove missing id is no-op`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0)))

        tree.remove(99L)

        val result = queryAll(tree, WorldBounds(-100.0, -100.0, 100.0, 100.0))
        assertThat(result.map { it.id }).containsExactly(1L)
    }

    @Test
    fun `many strokes survive subdivision and are all found`() {
        val strokes = (0 until 30).map { stroke(it.toLong(), it * 100.0 to 0.0) }
        val tree = Quadtree.build(strokes)

        val result = queryAll(tree, WorldBounds(-1000.0, -1000.0, 10000.0, 1000.0))

        assertThat(result).hasSize(30)
        assertThat(result.map { it.id }.toSet()).isEqualTo(strokes.map { it.id }.toSet())
    }

    @Test
    fun `findHitStrokeIds hits single-point stroke`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0)))

        val hits = tree.findHitStrokeIds(
            worldX = 0.0,
            worldY = 0.0,
            eraserRadius = 1.0,
            candidatesBuffer = ArrayList(),
            hitIdsBuffer = HashSet()
        )

        assertThat(hits).containsExactly(1L)
    }

    @Test
    fun `findHitStrokeIds hits stroke segment`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0, 10.0 to 0.0)))

        val hits = tree.findHitStrokeIds(
            worldX = 5.0,
            worldY = 0.0,
            eraserRadius = 1.0,
            candidatesBuffer = ArrayList(),
            hitIdsBuffer = HashSet()
        )

        assertThat(hits).containsExactly(1L)
    }

    @Test
    fun `findHitStrokeIds misses distant stroke`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0, 10.0 to 0.0)))

        val hits = tree.findHitStrokeIds(
            worldX = 100.0,
            worldY = 100.0,
            eraserRadius = 1.0,
            candidatesBuffer = ArrayList(),
            hitIdsBuffer = HashSet()
        )

        assertThat(hits).isEmpty()
    }

    @Test
    fun `findHitStrokeIds ignores stroke with no points`() {
        val empty = Stroke(
            id = 1L,
            points = emptyList(),
            brush = Brush(),
            bounds = WorldBounds(-1.0, -1.0, 1.0, 1.0)
        )
        val tree = Quadtree.build(listOf(empty))

        val hits = tree.findHitStrokeIds(
            worldX = 0.0,
            worldY = 0.0,
            eraserRadius = 1.0,
            candidatesBuffer = ArrayList(),
            hitIdsBuffer = HashSet()
        )

        assertThat(hits).isEmpty()
    }

    @Test
    fun `update with empty list clears the tree`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0), stroke(2L, 50.0 to 50.0)))

        tree.update(emptyList())

        assertThat(queryAll(tree, WorldBounds(-1000.0, -1000.0, 1000.0, 1000.0))).isEmpty()
    }

    @Test
    fun `update adds new stroke`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0)))

        tree.update(listOf(stroke(1L, 0.0 to 0.0), stroke(2L, 100.0 to 100.0)))

        val result = queryAll(tree, WorldBounds(-1000.0, -1000.0, 1000.0, 1000.0))
        assertThat(result.map { it.id }).containsExactly(1L, 2L)
    }

    @Test
    fun `update removes deleted stroke`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0), stroke(2L, 50.0 to 50.0)))

        tree.update(listOf(stroke(1L, 0.0 to 0.0)))

        val result = queryAll(tree, WorldBounds(-1000.0, -1000.0, 1000.0, 1000.0))
        assertThat(result.map { it.id }).containsExactly(1L)
    }

    @Test
    fun `update moves stroke to new bounds and not found at old bounds`() {
        val tree = Quadtree.build(listOf(stroke(1L, 0.0 to 0.0)))

        // Тот же id, но bounds сдвинулись.
        tree.update(listOf(stroke(1L, 500.0 to 500.0)))

        assertThat(queryAll(tree, WorldBounds(-100.0, -100.0, 100.0, 100.0))).isEmpty()
        assertThat(queryAll(tree, WorldBounds(400.0, 400.0, 600.0, 600.0)).map { it.id })
            .containsExactly(1L)
    }

    @Test
    fun `update with unchanged list matches build results`() {
        val strokes = (0 until 30).map { stroke(it.toLong(), it * 100.0 to 0.0) }
        val tree = Quadtree.build(strokes)

        tree.update(strokes)

        val area = WorldBounds(-1000.0, -1000.0, 10000.0, 1000.0)
        val updated = queryAll(tree, area)
        val fresh = queryAll(Quadtree.build(strokes), area)

        assertThat(updated).hasSize(30)
        assertThat(updated.map { it.id }.toSet()).isEqualTo(fresh.map { it.id }.toSet())
    }

    @Test
    fun `update with mixed changes keeps unchanged and applies add remove move`() {
        val tree = Quadtree.build(
            listOf(stroke(1L, 0.0 to 0.0), stroke(2L, 50.0 to 50.0), stroke(3L, 100.0 to 100.0))
        )

        // 1 — без изменений; 2 — удалён; 3 — сдвинут; 4 — новый.
        tree.update(
            listOf(stroke(1L, 0.0 to 0.0), stroke(3L, 300.0 to 300.0), stroke(4L, 400.0 to 400.0))
        )

        val all = queryAll(tree, WorldBounds(-1000.0, -1000.0, 1000.0, 1000.0))
        assertThat(all.map { it.id }).containsExactly(1L, 3L, 4L)

        // Сдвинутый 3 больше не находится по старым bounds.
        assertThat(queryAll(tree, WorldBounds(90.0, 90.0, 110.0, 110.0))).isEmpty()
    }
}
