package com.infinitecanvas.board.presentation.screen.board.controller

import com.infinitecanvas.board.domain.model.BoardSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardToolControllerTest {

    private fun controller(): BoardToolController =
        BoardToolController(
            onClearSelectionRequested = {},
            onSettingsChanged = {}
        )

    @Test
    fun `pinCurrentColor caps at 10 and evicts oldest mutable`() {
        val c = controller()
        val base = c.presetColors.value[0]

        // Дефолт 5 цветов; добавляем ещё 5 — доходим до лимита 10.
        for (i in 0 until 5) {
            c.pinCurrentColor(0xFF000000.toInt() or i)
        }
        assertEquals(10, c.presetColors.value.size)

        // 11-й цвет вытесняет самый старый пользовательский (индекс 1), базовый остаётся.
        val newest = 0xFFABCDEF.toInt()
        c.pinCurrentColor(newest)

        assertEquals(10, c.presetColors.value.size)
        assertEquals(base, c.presetColors.value[0])
        assertTrue(c.presetColors.value.contains(newest))
    }

    @Test
    fun `pinCurrentColor ignores duplicates`() {
        val c = controller()
        val existing = c.presetColors.value[1]
        val sizeBefore = c.presetColors.value.size

        c.pinCurrentColor(existing)

        assertEquals(sizeBefore, c.presetColors.value.size)
        assertEquals(1, c.presetColors.value.count { it == existing })
    }

    @Test
    fun `setSnappedBrushSize snaps to step 4 and clamps 4 to 32`() {
        val c = controller()

        c.setSnappedBrushSize(rawSize = 6f, step = 4f)
        assertEquals(8f, c.activeBrush.value.baseSize)

        c.setSnappedBrushSize(rawSize = 1f, step = 4f)
        assertEquals(4f, c.activeBrush.value.baseSize)

        c.setSnappedBrushSize(rawSize = 100f, step = 4f)
        assertEquals(32f, c.activeBrush.value.baseSize)
    }

    @Test
    fun `setInitialSettings restores palette and brush size`() {
        val c = controller()
        val settings = BoardSettings(palette = listOf(0xFF000001.toInt(), 0xFF000002.toInt()), brushSize = 16f)

        c.setInitialSettings(settings)

        assertEquals(listOf(0xFF000001.toInt(), 0xFF000002.toInt()), c.presetColors.value)
        assertEquals(16f, c.activeBrush.value.baseSize)
        assertEquals(0, c.selectedPresetIndex.value)
        assertEquals(settings.palette.first(), c.activeBrush.value.colorArgb)
    }

    @Test
    fun `removePresetColor keeps at least one color`() {
        val c = controller()

        while (c.presetColors.value.size > 1) {
            c.removePresetColor(c.presetColors.value.size - 1)
        }
        c.removePresetColor(0)

        assertEquals(1, c.presetColors.value.size)
    }

    @Test
    fun `currentSettings reflects palette and brush size`() {
        val c = controller()
        c.setSnappedBrushSize(rawSize = 20f, step = 4f)
        c.pinCurrentColor(0xFF123456.toInt())

        val settings = c.currentSettings()

        assertEquals(c.presetColors.value, settings.palette)
        assertEquals(20f, settings.brushSize)
    }
}
