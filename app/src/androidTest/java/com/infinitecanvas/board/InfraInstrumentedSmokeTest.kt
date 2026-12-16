package com.infinitecanvas.board

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InfraInstrumentedSmokeTest {

    @get:Rule
    val compose = createComposeRule(
        config = ComposeUiTestConfig(effectContext = object : MotionDurationScale {
            override val scaleFactor = 1f
        })
    )

    @Test
    fun formulaCollectionIsAvailableWithoutOpeningABoard() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(AppContainer(context).formulaStore.count() >= 0)
    }

    private val app by lazy { AppContainer(InstrumentationRegistry.getInstrumentation().targetContext) }

    private fun showLibrary() {
        compose.setContent {
            InfCanvasTheme {
                AppNavHost(
                    app.repository, app.thumbnailGenerator, app.imageStore, app.idGenerator,
                    app.applicationScope, app.settingsStore, app.boardTransfer, app.formulaStore
                )
            }
        }
    }

    @Test
    fun openingShowsOnlyTheBoardInsideExpandingBounds() {
        val open = mutableStateOf(false)
        compose.setContent {
            SharedTransitionLayout {
                AnimatedContent(open.value) { editor ->
                    Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                        val size = if (editor) Modifier.fillMaxSize() else Modifier.size(100.dp)
                        val bounds = boardBounds(1L, this@AnimatedContent, isPreview = !editor)
                        Box(size.then(bounds).background(if (editor) Color.Blue else Color.Red))
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { open.value = true }
        compose.mainClock.advanceTimeBy(144)
        val frame = compose.onRoot().captureToImage().toPixelMap()
        assertEquals(Color.Blue, frame[frame.width / 2, frame.height / 2])
    }

    @Test
    fun boardExpandsFromPreviewAndReturnsToCard() {
        val title = "Transition ${System.nanoTime()}"
        val id = runBlocking { app.repository.createBoard(title) }
        try {
            showLibrary()
            compose.waitUntil(5000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            val card = compose.onNodeWithText(title)
            val start = card.fetchSemanticsNode().boundsInRoot
            val back = compose.onNodeWithContentDescription("К списку досок")
            compose.mainClock.autoAdvance = false
            card.performClick()
            compose.mainClock.advanceTimeBy(144)
            val opening = back.fetchSemanticsNode().boundsInRoot
            compose.mainClock.advanceTimeBy(500)
            val full = back.fetchSemanticsNode().boundsInRoot
            assertTrue("opening=$opening full=$full", opening.top > full.top && opening.width < full.width)
            back.performClick()
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodesWithText(title).fetchSemanticsNodes().size > 1
            }
            compose.mainClock.advanceTimeBy(96)
            val closing = back.fetchSemanticsNode().boundsInRoot
            assertTrue("closing=$closing full=$full", closing.top > full.top && closing.width < full.width)
            compose.mainClock.autoAdvance = true
            back.assertDoesNotExist()
            assertEquals(start, card.fetchSemanticsNode().boundsInRoot)
        } finally {
            runBlocking { app.repository.deleteBoard(id) }
        }
    }

    @Test
    fun settingsOpensFromLibraryAndReturns() {
        showLibrary()
        fun openSidebar() {
            if (compose.onAllNodesWithContentDescription("Открыть папки").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithContentDescription("Открыть папки").performClick()
            }
        }
        openSidebar()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Настройки").performClick()
        compose.mainClock.advanceTimeBy(128)
        val back = compose.onNodeWithContentDescription("Назад")
        val entering = back.fetchSemanticsNode().boundsInRoot.left
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Удаление штриха перечёркиванием ручкой").assertIsDisplayed()
        assertTrue(entering > back.fetchSemanticsNode().boundsInRoot.left)
        back.performClick()
        openSidebar()
        compose.onNodeWithContentDescription("Новая папка").assertIsDisplayed()
    }

    @Test
    fun composeTestRuleWorks() {
        compose.setContent {
            Box(modifier = Modifier.fillMaxSize())
        }
        compose.waitForIdle()
        assertTrue(true) // если дошли сюда — Rule откомпилирован и работает
    }
}
