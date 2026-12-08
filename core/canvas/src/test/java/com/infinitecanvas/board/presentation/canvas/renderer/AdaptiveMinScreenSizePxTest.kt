package com.infinitecanvas.board.presentation.canvas.renderer

import org.junit.Assert.assertEquals
import org.junit.Test

// Чистая функция без Android/Compose-зависимостей — обычный JVM-тест без Robolectric.
class AdaptiveMinScreenSizePxTest {

    @Test
    fun `under budget returns base size`() {
        assertEquals(1f, adaptiveMinScreenSizePx(visibleCount = 150, budget = 1500, baseSizePx = 1f), 0f)
    }

    @Test
    fun `at budget returns base size`() {
        assertEquals(1f, adaptiveMinScreenSizePx(visibleCount = 1500, budget = 1500, baseSizePx = 1f), 0f)
    }

    @Test
    fun `over budget scales linearly`() {
        assertEquals(2f, adaptiveMinScreenSizePx(visibleCount = 3000, budget = 1500, baseSizePx = 1f), 0f)
    }

    @Test
    fun `over budget scales with base size`() {
        assertEquals(4f, adaptiveMinScreenSizePx(visibleCount = 3000, budget = 1500, baseSizePx = 2f), 0f)
    }

    @Test
    fun `slightly over budget scales slightly`() {
        val result = adaptiveMinScreenSizePx(visibleCount = 1501, budget = 1500, baseSizePx = 1f)
        assertEquals(1501f / 1500f, result, 1e-6f)
    }

    @Test
    fun `uses default budget and base size`() {
        // Дефолты: budget = MAX_STROKES_PER_FRAME (1500), baseSizePx = 1f.
        assertEquals(1f, adaptiveMinScreenSizePx(visibleCount = 100), 0f)
        assertEquals(2f, adaptiveMinScreenSizePx(visibleCount = 3000), 0f)
    }
}
