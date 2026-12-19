package com.infinitecanvas.board.presentation.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.presentation.canvas.renderer.GridLines
import com.infinitecanvas.board.presentation.canvas.renderer.drawBatchedWorldGrid
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class HardwareGridTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun denseGridTracksFractionalPanZoomAndColorChanges() {
        val camera = mutableStateOf(ViewportState(10.25, 16.75, .4))
        val color = mutableStateOf(Color.Red)
        compose.setContent {
            val lines = remember { GridLines(hardware = true) }
            checkNotNull(lines.shader)
            Canvas(Modifier.size(100.dp).testTag("grid")) {
                drawRect(Color.White)
                val v = camera.value
                drawBatchedWorldGrid(
                    v, v.screenToWorldX(0f), v.screenToWorldY(0f),
                    v.screenToWorldX(size.width), v.screenToWorldY(size.height),
                    size.width, size.height, color.value, lines
                )
            }
        }
        val grid = compose.onNodeWithTag("grid")
        val first = grid.captureToImage().toPixelMap()
        assertEquals(.25f, first[10, 4].green, .04f)
        assertEquals(.75f, first[9, 4].green, .04f)
        assertEquals(.25f, first[30, 4].blue, .04f)
        assertEquals(.0625f, first[10, 16].green, .04f)
        assertEquals(1f, first[10, 16].red, .04f)

        compose.runOnIdle {
            camera.value = ViewportState(-12.5, 5.5, .5)
            color.value = Color.Blue.copy(alpha = .5f)
        }
        val next = grid.captureToImage().toPixelMap()
        assertEquals(1f, next[10, 4].green, .04f)
        assertEquals(.5f, next[12, 4].red, .04f)
        assertEquals(.25f, next[37, 5].red, .04f)
        assertEquals(1f, next[37, 5].blue, .04f)
    }
}
