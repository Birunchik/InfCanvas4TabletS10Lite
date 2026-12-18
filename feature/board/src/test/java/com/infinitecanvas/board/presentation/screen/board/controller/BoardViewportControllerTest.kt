package com.infinitecanvas.board.presentation.screen.board.controller

import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Динамический минимум зума: граница считается по фигуре, описывающей всё
 * содержимое доски, и не опускается ниже масштаба, при котором эта фигура
 * целиком помещается на экране. Верхняя граница — 400 %.
 *
 * Canvas в тестах 1000×800 px: полезная площадь 90 % → 900×720.
 */
class BoardViewportControllerTest {

    private fun controller(
        content: WorldBounds?,
        canvasWidth: Int = 1000,
        canvasHeight: Int = 800
    ): BoardViewportController = BoardViewportController(
        onViewportChanged = {},
        contentBounds = { content }
    ).apply { updateCanvasSize(canvasWidth, canvasHeight) }

    @Test
    fun emptyBoard_keepsLegacyMinimum() {
        val c = controller(content = null)

        assertEquals(0.15, c.minScaleForContent(), EPS)

        c.onTransform(panX = 0f, panY = 0f, zoom = 0.01f, centroidX = 500f, centroidY = 400f)
        assertEquals(0.15, c.viewportState.value.scale, EPS)
    }

    @Test
    fun wideContent_fitsByWidth() {
        // 900/3000 = 0.3; по высоте 720/500 = 1.44 → берём меньшее.
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))

        assertEquals(0.3, c.minScaleForContent(), EPS)
    }

    @Test
    fun tallContent_fitsByHeight() {
        // 900/100 = 9; 720/3000 = 0.24 → берём меньшее.
        val c = controller(content = WorldBounds(0.0, 0.0, 100.0, 3000.0))

        assertEquals(0.24, c.minScaleForContent(), EPS)
    }

    @Test
    fun smallContent_minimumDoesNotExceedOneHundredPercent() {
        // Вписать 10×10 можно и при 72×, но минимум выше 100 % не поднимаем,
        // иначе маленькую доску нельзя было бы отдалить до обычного масштаба.
        val c = controller(content = WorldBounds(0.0, 0.0, 10.0, 10.0))

        assertEquals(1.0, c.minScaleForContent(), EPS)
    }

    @Test
    fun contentAwayFromOrigin_usesExtentOnly() {
        // Смещение фигуры не влияет на нужный масштаб: важны только размеры.
        val near = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))
        val far = controller(content = WorldBounds(50_000.0, -20_000.0, 53_000.0, -19_500.0))

        assertEquals(near.minScaleForContent(), far.minScaleForContent(), EPS)
    }

    @Test
    fun zoomOut_isClampedToContentFit() {
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))

        c.onTransform(panX = 0f, panY = 0f, zoom = 0.01f, centroidX = 500f, centroidY = 400f)

        assertEquals(0.3, c.viewportState.value.scale, EPS)
    }

    @Test
    fun zoomIn_isClampedToFourHundredPercent() {
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))

        c.onTransform(panX = 0f, panY = 0f, zoom = 100f, centroidX = 500f, centroidY = 400f)

        assertEquals(4.0, c.viewportState.value.scale, EPS)
    }

    @Test
    fun ordinaryZoomIn_staysBelowMaximum() {
        val c = controller(content = null)

        c.onTransform(panX = 0f, panY = 0f, zoom = 2f, centroidX = 500f, centroidY = 400f)

        assertEquals(2.0, c.viewportState.value.scale, EPS)
    }

    @Test
    fun visibleTop_reducesAvailableHeightForFit() {
        // Canvas 1000×800, но 300 px сверху закрыты шапкой + тулбаром:
        // видимая высота 500 → полезная 450. Контент 100×1000:
        // без перекрытия было бы 720/1000 = 0.72, с перекрытием — 450/1000 = 0.45.
        val c = controller(content = WorldBounds(0.0, 0.0, 100.0, 1000.0))
        assertEquals(0.72, c.minScaleForContent(), EPS)

        c.updateVisibleTop(300)
        assertEquals(0.45, c.minScaleForContent(), EPS)
    }

    @Test
    fun visibleTop_doesNotAffectFitByWidth() {
        // Если узкое место — ширина, перекрытие сверху ничего не меняет.
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 100.0))
        c.updateVisibleTop(300)

        assertEquals(0.3, c.minScaleForContent(), EPS)
    }

    @Test
    fun visibleTop_negativeValueIsIgnored() {
        val c = controller(content = WorldBounds(0.0, 0.0, 100.0, 1000.0))
        c.updateVisibleTop(-50)

        assertEquals(0.72, c.minScaleForContent(), EPS)
    }

    @Test
    fun visibleTop_largerThanCanvasKeepsPositiveVisibleHeight() {
        // Патология (например, нулевой layout canvas): не делим на ноль и не получаем 0.
        val c = controller(content = WorldBounds(0.0, 0.0, 100.0, 1000.0))
        c.updateVisibleTop(5000)

        assertTrue(c.minScaleForContent() > 0.0)
        assertTrue(c.minScaleForContent() <= 1.0)
    }

    @Test
    fun legacyScaleBelowMinimum_isNotRaisedByPan() {
        // Доска, сохранённая до появления динамического минимума (0.1 при fit 0.3).
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))
        c.setViewport(ViewportState(scale = 0.1))

        c.onTransform(panX = 5f, panY = 5f, zoom = 1f, centroidX = 500f, centroidY = 400f)
        assertEquals(
            "пан не должен подтягивать масштаб к минимуму",
            0.1, c.viewportState.value.scale, EPS
        )

        c.onTransform(panX = 0f, panY = 0f, zoom = 0.5f, centroidX = 500f, centroidY = 400f)
        assertEquals(
            "отдаляться ниже минимума нельзя даже из легаси-состояния",
            0.1, c.viewportState.value.scale, EPS
        )

        c.onTransform(panX = 0f, panY = 0f, zoom = 5f, centroidX = 500f, centroidY = 400f)
        assertEquals("приближение из легаси-состояния разрешено", 0.5, c.viewportState.value.scale, EPS)
    }

    @Test
    fun afterLegacyZoomIn_zoomOutStopsAtMinimum() {
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))
        c.setViewport(ViewportState(scale = 0.1))

        c.onTransform(panX = 0f, panY = 0f, zoom = 10f, centroidX = 500f, centroidY = 400f)
        c.onTransform(panX = 0f, panY = 0f, zoom = 0.01f, centroidX = 500f, centroidY = 400f)

        assertEquals(0.3, c.viewportState.value.scale, EPS)
    }

    @Test
    fun setViewport_clampsSavedScaleToMaximum() {
        val c = controller(content = null)

        c.setViewport(ViewportState(offsetX = 10.0, offsetY = 20.0, scale = 8.0))

        assertEquals(4.0, c.viewportState.value.scale, EPS)
        // Смещение не трогаем — меняем только масштаб.
        assertEquals(10.0, c.viewportState.value.offsetX, EPS)
        assertEquals(20.0, c.viewportState.value.offsetY, EPS)
    }

    @Test
    fun resetToHundredPercent_isNotClampedByDynamicMinimum() {
        // На очень большой доске минимум может быть ниже 100 %, но сброс всегда даёт 100 %.
        val c = controller(content = WorldBounds(0.0, 0.0, 100_000.0, 100_000.0))
        c.onTransform(panX = 0f, panY = 0f, zoom = 0.01f, centroidX = 500f, centroidY = 400f)

        c.fitToCurrentCenter()

        assertEquals(1.0, c.viewportState.value.scale, EPS)
    }

    @Test
    fun zoomLock_keepsScale() {
        val c = controller(content = WorldBounds(0.0, 0.0, 3000.0, 500.0))
        c.toggleZoomLock()

        c.onTransform(panX = 0f, panY = 0f, zoom = 0.5f, centroidX = 500f, centroidY = 400f)

        assertEquals(1.0, c.viewportState.value.scale, EPS)
    }

    @Test
    fun onlyZoomingOutNeedsContentBounds() {
        var queries = 0
        val c = BoardViewportController({}, { queries++; null })
        c.onTransform(10f, -5f, 1f, 500f, 400f)
        assertEquals(ViewportState(10.0, -5.0, 1.0), c.viewportState.value)
        c.onTransform(0f, 0f, 2f, 500f, 400f)
        c.toggleZoomLock()
        c.onTransform(7f, 3f, .5f, 500f, 400f)
        assertEquals(ViewportState(-473.0, -407.0, 2.0), c.viewportState.value)
        assertEquals(0, queries)
        c.toggleZoomLock()
        c.onTransform(0f, 0f, .5f, 500f, 400f)
        assertEquals(1, queries)
    }

    @Test
    fun clampedOrLockedPinchWithoutPanDoesNotRequestSave() {
        var changes = 0
        val c = BoardViewportController({ changes++ })
        c.setViewport(ViewportState(0.1, 0.2, 4.0))
        c.onTransform(0f, 0f, 2f, 500f, 400f)
        c.toggleZoomLock()
        c.onTransform(0f, 0f, .5f, 500f, 400f)
        assertEquals(0, changes)
        assertEquals(ViewportState(0.1, 0.2, 4.0), c.viewportState.value)
        c.onTransform(3f, 0f, .5f, 500f, 400f)
        assertEquals(1, changes)
    }

    private companion object {
        const val EPS = 1e-9
    }
}
