package com.infinitecanvas.board.presentation.screen.board.hud

import com.infinitecanvas.board.domain.model.ViewportState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onAllNodesWithContentDescription
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.feature.board.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Меню открывается только при нажатии на уже выбранный инструмент. */
@RunWith(AndroidJUnit4::class)
class BoardTopBarTest {

    @get:Rule
    val composeRule = createComposeRule(
        config = ComposeUiTestConfig(effectContext = object : MotionDurationScale {
            override val scaleFactor = 1f
        })
    )

    private var activeTool by mutableStateOf(CanvasTool.BRUSH)
    private var activeBrush by mutableStateOf(Brush(type = BrushType.BALLPOINT))

    private var mode by mutableStateOf(LassoMode.FREEHAND)
    private var additive by mutableStateOf(false)

    @Test
    fun compactBar_keepsToolsAndHistoryAbovePalette() {
        setBar(Modifier.width(320.dp))
        fun bounds(id: Int) = composeRule.onNodeWithContentDescription(string(id))
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pen = bounds(R.string.brush_ballpoint)
        val redo = bounds(R.string.action_redo)
        assertEquals(pen.center.y, redo.center.y, 1f)
        org.junit.Assert.assertTrue(bounds(R.string.action_open_palette).top >= redo.bottom)
    }

    @Test
    fun darkCompactPanels_keepMediaAndZoomAccessibleWithLargeText() {
        val viewport = mutableStateOf(ViewportState(scale = 1.25))
        val title = "Заметки ".repeat(20)
        composeRule.setContent {
            val density = Density(LocalDensity.current.density, fontScale = 1.6f)
            CompositionLocalProvider(LocalDensity provides density) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Column(Modifier.width(320.dp)) {
                        BoardHeaderBar(
                            title = title, onFormulas = {}, createTempCameraFile = { error("camera") },
                            onImageUriReady = {}, onNavigateBack = {}
                        )
                        BoardBottomHud(
                            viewport = viewport, isZoomLocked = true, selectedCount = 0,
                            hasSelectedImage = true, hasClipboardContent = true,
                            isSelectedImagePinned = true, cropMode = false,
                            onTogglePinSelectedImage = {}, onToggleZoomLock = {}, onResetZoom = {},
                            onCopySelected = {}, onPasteClipboard = {}, onDeleteSelected = {},
                            onDeleteSelectedImage = {}, onEnterCropMode = {},
                            onApplyCrop = {}, onCancelCrop = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText(title).assertIsDisplayed()
        fun action(id: Int) = composeRule.onNodeWithContentDescription(string(id)).assertIsDisplayed()
        action(R.string.action_take_photo)
        action(R.string.action_unpin_image).assertIsOn()
        action(R.string.action_paste_clipboard)
        action(R.string.zoom_locked).assertIsOn()
        composeRule.onNodeWithText("125%").assertIsDisplayed()
        composeRule.runOnIdle { viewport.value = ViewportState(120.0, 60.0, 1.254) }
        composeRule.onNodeWithText("125%").assertIsDisplayed()
        composeRule.runOnIdle { viewport.value = ViewportState(scale = 1.256) }
        composeRule.onNodeWithText("126%").assertIsDisplayed()
    }

    @Test
    fun palette_updatesPreviewAndPinsAdjustedColor() {
        var pinned: Int? = null
        composeRule.setContent {
            ColorPickerSection(
                selectedPresetIndex = null, activeBrushColor = android.graphics.Color.RED,
                presetColors = listOf(android.graphics.Color.BLACK),
                onSelectColor = {}, onSelectPresetIndex = {}, onRemovePresetColor = {},
                onUpdatePresetColor = { _, _ -> }, onPinColor = { pinned = it }
            )
        }
        composeRule.onNodeWithContentDescription(string(R.string.action_open_palette)).performClick()
        composeRule.onNodeWithText("#FF0000").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.color_slider_hue))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(120f) }
        composeRule.onNodeWithText("#00FF00").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.action_pin_color)).performClick()
        composeRule.runOnIdle { assertEquals(android.graphics.Color.GREEN, pinned) }
        composeRule.onNodeWithText("#00FF00").assertDoesNotExist()
    }

    @Test
    fun pinningInFullPalette_revealsNewSwatchAndAllowsRemoval() {
        val red = android.graphics.Color.RED
        val initial = List(10) { android.graphics.Color.rgb(0, 0, it) }
        var palette by mutableStateOf(initial)
        var selected by mutableStateOf<Int?>(null)
        composeRule.setContent {
            ColorPickerSection(
                modifier = Modifier.width(180.dp),
                selectedPresetIndex = selected,
                activeBrushColor = red,
                presetColors = palette,
                onSelectColor = {},
                onSelectPresetIndex = { selected = it },
                onRemovePresetColor = { index -> palette = palette.filterIndexed { i, _ -> i != index } },
                onUpdatePresetColor = { _, _ -> },
                onPinColor = {
                    palette = listOf(initial.first()) + initial.drop(2) + it
                    selected = palette.lastIndex
                }
            )
        }
        fun tap(id: Int) = composeRule.onNodeWithContentDescription(string(id)).performClick()
        tap(R.string.action_open_palette)
        tap(R.string.action_pin_color)
        val swatch = composeRule.onNodeWithContentDescription(string(R.string.color_slider_hue) + " #FF0000")
        swatch.assertIsDisplayed().performClick()
        tap(R.string.action_delete_color)
        swatch.assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf(initial.first()) + initial.drop(2), palette) }
    }

    @Test
    fun equalColors_selectOnlyTappedSwatchAndOpenEditorOnSecondTap() {
        val red = android.graphics.Color.RED
        var selected by mutableStateOf<Int?>(1)
        composeRule.setContent {
            ColorPickerSection(
                selectedPresetIndex = selected,
                activeBrushColor = red,
                presetColors = listOf(android.graphics.Color.BLACK, red, red),
                onSelectColor = {}, onSelectPresetIndex = { selected = it },
                onRemovePresetColor = {}, onUpdatePresetColor = { _, _ -> }, onPinColor = {}
            )
        }
        val reds = composeRule.onAllNodesWithContentDescription(string(R.string.color_slider_hue) + " #FF0000")
        reds[0].assertIsSelected()
        reds[1].assertIsNotSelected().performClick()
        val delete = composeRule.onNodeWithContentDescription(string(R.string.action_delete_color))
        delete.assertDoesNotExist()
        reds[0].assertIsNotSelected()
        reds[1].assertIsSelected().performClick()
        delete.assertIsDisplayed()
    }

    @Test
    fun highlighterMenu_showsToolNameAndSettings() {
        activeBrush = Brush(type = BrushType.HIGHLIGHTER)
        setBar()
        composeRule.onNodeWithContentDescription(string(R.string.brush_highlighter)).performClick()
        composeRule.onNodeWithText(string(R.string.brush_highlighter)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.brush_menu_opacity)).assertIsDisplayed()
    }

    @Test
    fun brushSlider_updatesSizeOnFourPixelSteps() {
        setBar(Modifier.width(320.dp))
        composeRule.onNodeWithContentDescription(string(R.string.brush_menu_width))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(23f) }
        composeRule.runOnIdle { assertEquals(24f, activeBrush.baseSize, 0f) }
    }

    @Test
    fun brushSlider_tapsAtBothEndsUpdateVisibleAndSpokenSize() {
        setBar(Modifier.width(320.dp))
        val slider = composeRule.onNodeWithContentDescription(string(R.string.brush_menu_width))
        for (size in listOf(32, 4)) {
            slider.performTouchInput {
                // Material расширяет семантические границы за пределы видимой шкалы.
                val inset = 14.dp.toPx()
                click(center.copy(x = if (size == 32) width - inset else inset))
            }
            composeRule.runOnIdle { assertEquals(size.toFloat(), activeBrush.baseSize, 0f) }
            val value = string(R.string.brush_size_format).format(size)
            composeRule.onNodeWithText(value).assertIsDisplayed()
            slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value))
        }
    }

    @Test
    fun sharedHighlight_followsBrushAndEraser() {
        setBar(Modifier.width(320.dp))
        fun tool(id: Int) = composeRule.onNodeWithContentDescription(string(id))
        fun checkPosition(id: Int) {
            val highlight = composeRule.onNodeWithTag("toolHighlight").fetchSemanticsNode().boundsInRoot
            val button = tool(id).assertIsOn().fetchSemanticsNode().boundsInRoot
            assertEquals(button.center.x, highlight.center.x, 1f)
            assertEquals(button.center.y, highlight.center.y, 1f)
        }
        checkPosition(R.string.brush_ballpoint)
        tool(R.string.tool_eraser).performClick()
        checkPosition(R.string.tool_eraser)
        tool(R.string.brush_highlighter).performClick()
        checkPosition(R.string.brush_highlighter)
    }

    private fun setBar(modifier: Modifier = Modifier) {
        composeRule.setContent {
            BoardTopBar(
                modifier = modifier,
                activeTool = activeTool,
                activeBrush = activeBrush,
                canUndo = true,
                canRedo = true,
                presetColors = listOf(0xFF000000.toInt()),
                selectedPresetIndex = 0,
                onSelectBrushType = { type ->
                    activeTool = CanvasTool.BRUSH
                    activeBrush = activeBrush.copy(type = type)
                },
                onSelectEraser = { activeTool = CanvasTool.ERASER },
                onSelectLasso = { activeTool = CanvasTool.LASSO },
                lassoMode = mode,
                addToSelection = additive,
                onModeChange = { mode = it },
                onAddChange = { additive = it },
                onUndo = {},
                onRedo = {},
                onSetBrushSize = { activeBrush = activeBrush.copy(baseSize = it) },
                onSelectColor = {},
                onSelectPresetIndex = {},
                onRemovePresetColor = {},
                onUpdatePresetColor = { _, _ -> },
                onPinColor = {}
            )
        }
        composeRule.waitForIdle()
    }

    @Test
    fun tapOnActiveBrush_opensBrushMenu() {
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.brush_ballpoint)).performClick()

        composeRule.onNodeWithText(string(R.string.brush_menu_width)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.brush_menu_tilt)).assertIsDisplayed()
    }

    @Test
    fun tapOnInactiveBrush_selectsBrushAndKeepsMenuClosed() {
        activeTool = CanvasTool.BRUSH
        activeBrush = Brush(type = BrushType.HIGHLIGHTER)
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.brush_ballpoint)).performClick()
        composeRule.waitForIdle()

        assertEquals(CanvasTool.BRUSH, activeTool)
        assertEquals(BrushType.BALLPOINT, activeBrush.type)
        composeRule.onNodeWithText(string(R.string.brush_menu_width)).assertDoesNotExist()
    }

    @Test
    fun tapOnActiveEraser_opensEraserMenu() {
        activeTool = CanvasTool.ERASER
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.tool_eraser)).performClick()

        composeRule.onNodeWithText(string(R.string.eraser_menu_size)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.eraser_menu_scribble)).assertIsDisplayed()
    }

    @Test
    fun lassoHighlight_movesAcrossMenuBeforeDismissal() {
        activeTool = CanvasTool.LASSO
        setBar()
        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.waitForIdle()
        val target = composeRule.onNodeWithContentDescription(string(R.string.lasso_screenshot))
        val end = target.fetchSemanticsNode().boundsInRoot.center.x
        val highlight = composeRule.onNodeWithTag("lassoHighlight")
        val start = highlight.fetchSemanticsNode().boundsInRoot.center.x
        composeRule.mainClock.autoAdvance = false
        target.performClick()
        composeRule.mainClock.advanceTimeBy(112)
        val middle = highlight.fetchSemanticsNode().boundsInRoot.center.x
        org.junit.Assert.assertTrue(middle > start && middle < end)
        assertEquals(LassoMode.SCREENSHOT, mode)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        highlight.assertDoesNotExist()
    }

    @Test
    fun lassoOpensOnSecondTapAndKeepsAdditiveSettingAcrossModes() {
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.waitForIdle()

        assertEquals(CanvasTool.LASSO, activeTool)
        composeRule.onNodeWithText(string(R.string.tool_lasso)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(string(R.string.lasso_freehand)).assertDoesNotExist()

        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).assertIsOn().performClick()
        composeRule.onNodeWithText(string(R.string.tool_lasso)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.lasso_freehand)).assertDoesNotExist()
        val buttons = listOf(R.string.lasso_freehand, R.string.lasso_rectangle, R.string.lasso_screenshot)
            .map { composeRule.onNodeWithContentDescription(string(it)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        assertEquals(1, buttons.map { it.center.y }.distinct().size)
        org.junit.Assert.assertTrue(buttons.zipWithNext().all { (left, right) -> left.right <= right.left })
        composeRule.onNodeWithText(string(R.string.lasso_menu_additive)).performClick().assertIsOn()
        composeRule.onNodeWithContentDescription(string(R.string.lasso_rectangle)).performClick()
        composeRule.waitForIdle()
        assertEquals(LassoMode.RECTANGLE, mode)
        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.lasso_screenshot)).performClick()
        composeRule.waitForIdle()
        assertEquals(LassoMode.SCREENSHOT, mode)
        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.onNodeWithText(string(R.string.lasso_menu_additive)).assertIsNotEnabled().assertIsOn()
    }

    @Test
    fun screenshotOpensSystemChooserWithReadablePng() {
        val uri = android.net.Uri.parse("content://test/screenshot.png")
        val chooser = screenshotChooser(uri, "Share")
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals(android.content.Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
        assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            send.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun string(resId: Int): String =
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(resId)
}
