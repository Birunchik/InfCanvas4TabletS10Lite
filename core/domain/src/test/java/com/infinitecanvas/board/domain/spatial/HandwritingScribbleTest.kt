package com.infinitecanvas.board.domain.spatial

import com.google.common.truth.Truth.assertThat
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import org.junit.Test

// Упрощённые траектории в локальных координатах без времени, давления и данных доски.
// Для lim исходный жест исчез после стирания, поэтому зигзаг задан вручную.
class HandwritingScribbleTest {
    private fun path(id: Long, coordinates: String): Stroke {
        val points = coordinates.split(" ").map {
            val (x, y) = it.split(",")
            StrokePoint(x.toDouble(), y.toDouble(), 1f)
        }
        return Stroke.create(id, points, Brush())
    }

    @Test
    fun `short overlapping sweeps erase all four strokes of privet`() {
        val word = listOf(
            path(4, "7,51 7,87 23,58 25,84"),
            path(5, "34,51 35,59 25,168 28,154 36,69 42,51 46,48 50,56 50,75 46,86 41,86"),
            path(
                6,
                "57,62 59,61 55,83 58,90 66,83 74,57 71,79 74,86 89,61 101,32 105,11 103,0 " +
                    "98,4 93,18 86,58 88,83 92,88 98,88 104,76 102,65 94,63 89,73"
            ),
            path(
                7,
                "101,88 110,81 121,65 127,51 125,47 121,49 114,61 112,80 116,87 124,88 133,80 " +
                    "145,49 139,89 154,58 158,56 153,88 156,88 173,53 171,92 176,95 186,84"
            )
        )
        val gesture = path(
            10,
            "181,55 199,52 190,58 94,90 151,49 104,73 67,83 120,46 117,45 67,71 0,95 59,58 " +
                "69,49 66,48 1,82"
        )
        for (letter in word) assertThat(StrokeCrossing.recognize(letter)).isNull()
        assertThat(StrokeCrossing.findCrossedIds(gesture, Quadtree.build(word)))
            .containsExactly(4L, 5L, 6L, 7L)
    }

    @Test
    fun `diagonal scribble erases connected hello including ascenders`() {
        val word = path(
            15,
            "5,116 16,99 27,75 34,55 35,35 31,36 27,51 13,142 23,118 36,98 38,103 33,142 " +
                "37,142 51,126 58,111 58,105 55,105 50,115 48,131 52,141 57,142 73,117 90,77 " +
                "99,44 98,18 96,18 90,38 76,115 74,142 76,147 79,145 112,66 121,33 123,6 114,35 " +
                "108,68 102,118 103,143 125,93 116,121 115,141 119,144 122,142 133,130 143,107 " +
                "140,101 131,103"
        )
        val gesture = path(
            16,
            "135,96 138,104 57,137 51,138 112,92 107,92 25,128 101,74 121,55 119,55 44,98 " +
                "0,119 64,75 102,43 114,28 100,33 48,66"
        )
        assertThat(StrokeCrossing.recognize(word)).isNull()
        assertThat(StrokeCrossing.findCrossedIds(gesture, Quadtree.build(listOf(word))))
            .containsExactly(15L)
    }

    @Test
    fun `a raised offset dot follows the stem in lim`() {
        val word = listOf(
            path(19, "0,100 19,62 29,37 32,12 27,6 21,14 16,33 13,69 16,98 21,103 26,101"),
            path(20, "38,61 40,61 42,67 41,101"),
            path(21, "51,27 56,33"),
            path(22, "58,67 61,74 63,104 76,71 79,104 82,105 86,100 99,77 99,112")
        )
        val gesture = path(25, "-10,69 112,69 112,78 -10,78 -10,88 112,88 112,96 -10,96")
        for (letter in word) assertThat(StrokeCrossing.recognize(letter)).isNull()
        assertThat(StrokeCrossing.findCrossedIds(gesture, Quadtree.build(word)))
            .containsExactly(19L, 20L, 21L, 22L)
    }
}
