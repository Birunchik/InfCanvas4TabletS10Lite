package com.infinitecanvas.board.presentation.screen.board.hud

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.feature.board.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Меню лассо открывается сразу, кистей и ластика — при повторном нажатии. */
@RunWith(AndroidJUnit4::class)
class BoardTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var activeTool by mutableStateOf(CanvasTool.BRUSH)
    private var activeBrush by mutableStateOf(Brush(type = BrushType.BALLPOINT))

    private var mode by mutableStateOf(LassoMode.FREEHAND)
    private var additive by mutableStateOf(false)

    private fun setBar() {
        composeRule.setContent {
            BoardTopBar(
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
                onSetBrushSize = {},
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
    fun lassoOpensImmediatelyAndKeepsAdditiveSettingAcrossModes() {
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.waitForIdle()

        assertEquals(CanvasTool.LASSO, activeTool)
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
