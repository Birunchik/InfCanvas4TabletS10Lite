package com.infinitecanvas.board.presentation.screen.board.huds

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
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

/**
 * Меню инструментов верхней панели доски: нажатие на уже выбранный инструмент
 * открывает его меню, нажатие на невыбранный — только выбирает инструмент.
 * Пункты меню пока без действий, поэтому проверяется их появление.
 */
@RunWith(AndroidJUnit4::class)
class BoardTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var activeTool by mutableStateOf(CanvasTool.BRUSH)
    private var activeBrush by mutableStateOf(Brush(type = BrushType.BALLPOINT))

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
    fun tapOnInactiveLasso_selectsIt_thenSecondTapOpensMenu() {
        setBar()

        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()
        composeRule.waitForIdle()

        assertEquals(CanvasTool.LASSO, activeTool)
        composeRule.onNodeWithText(string(R.string.lasso_menu_fill)).assertDoesNotExist()

        composeRule.onNodeWithContentDescription(string(R.string.tool_lasso)).performClick()

        composeRule.onNodeWithText(string(R.string.lasso_menu_fill)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.lasso_menu_additive)).assertIsDisplayed()
    }

    private fun string(resId: Int): String =
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(resId)
}
