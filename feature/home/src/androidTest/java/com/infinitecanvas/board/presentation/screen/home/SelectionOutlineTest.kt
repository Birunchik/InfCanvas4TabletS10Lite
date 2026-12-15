package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.infinitecanvas.board.presentation.screen.home.pane.SelectionHeader
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.card.BoardPreviewCard
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SelectionOutlineTest {
    @get:Rule
    val composeRule = createComposeRule(
        config = ComposeUiTestConfig(
            effectContext = object : MotionDurationScale {
                override val scaleFactor = 0f
            }
        )
    )

    @Test
    fun headerSlidesUpAndReturnsWithSystemAnimationsOff() {
        val active = mutableStateOf(false)
        composeRule.setContent {
            SelectionHeader(
                selectionBar = if (!active.value) null else ({
                    Box(Modifier.fillMaxSize().background(Color.Black))
                }),
                modifier = Modifier.size(100.dp).testTag("header")
            ) {
                Box(Modifier.fillMaxSize().background(Color.White))
            }
        }
        fun checkHeader(top: Color, bottom: Color) {
            val pixels = composeRule.onNodeWithTag("header").captureToImage().toPixelMap()
            assertEquals(top, pixels[10, 5])
            assertEquals(bottom, pixels[10, pixels.height - 6])
        }
        composeRule.mainClock.autoAdvance = false
        checkHeader(Color.White, Color.White)
        active.value = true
        composeRule.mainClock.advanceTimeBy(144)
        checkHeader(Color.White, Color.Black)
        composeRule.mainClock.advanceTimeBy(200)
        checkHeader(Color.Black, Color.Black)
        active.value = false
        composeRule.mainClock.advanceTimeBy(144)
        checkHeader(Color.White, Color.Black)
        composeRule.mainClock.advanceTimeBy(200)
        checkHeader(Color.White, Color.White)
    }

    @Test
    fun outlineSpreadsFromTopRightAndFinishesFasterOnTap() {
        val selected = mutableStateOf(false)
        val item = BoardSummary(
            id = 1L, folderId = null, title = "Alpha", updatedAt = 0L,
            thumbnailPath = null, strokesCount = 0
        )
        composeRule.setContent {
            InfCanvasTheme {
                BoardPreviewCard(
                    board = item, folderName = null, isSelected = selected.value, selectionMode = true,
                    onOpenBoard = {}, onToggleSelection = { selected.value = !selected.value },
                    onLongPress = { selected.value = true }, onRequestRename = {}, onRequestMove = {},
                    onRequestShare = {}, onRequestExport = {}, onRequestPin = {}, onRequestDelete = {},
                    modifier = Modifier.width(240.dp)
                )
            }
        }
        val card = composeRule.onNodeWithText("Alpha")
        fun checkEdges(start: Boolean, end: Boolean) {
            val pixels = card.captureToImage().toPixelMap()
            val inset = with(composeRule.density) { 3.dp.roundToPx() + 1.dp.toPx().toInt() }
            val width = pixels.width
            val height = (width - with(composeRule.density) { 6.dp.roundToPx() }) / 1.6f
            fun black(x: Int, y: Int) = pixels[x, y].luminance() < 0.1f
            assertEquals(start, black(width * 3 / 4, inset))
            assertEquals(start, black(width - inset - 1, (height / 3).toInt()))
            assertEquals(end, black(inset, (height * 0.85f).toInt()))
        }
        composeRule.mainClock.autoAdvance = false
        val idle = card.captureToImage().toPixelMap()[40, 40]
        card.performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(160)
        assertEquals(idle, card.captureToImage().toPixelMap()[40, 40])
        checkEdges(start = false, end = false)
        card.performTouchInput { cancel() }
        card.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.mainClock.advanceTimeBy(208)
        checkEdges(start = true, end = false)
        composeRule.mainClock.advanceTimeBy(300)
        checkEdges(start = true, end = true)
        card.performClick()
        composeRule.mainClock.advanceTimeBy(208)
        checkEdges(start = false, end = false)
        card.performClick()
        composeRule.mainClock.advanceTimeBy(208)
        checkEdges(start = true, end = true)
    }
}
