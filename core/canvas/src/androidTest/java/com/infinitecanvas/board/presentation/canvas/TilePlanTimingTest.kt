package com.infinitecanvas.board.presentation.canvas

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.RasterMode
import com.infinitecanvas.board.testing.FakeImageStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TilePlanTimingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun planMatchesEachCommittedCameraBeforeDraw() {
        val strokes = listOf(Stroke.create(1L, listOf(
            StrokePoint(10.0, 10.0, .5f), StrokePoint(30.0, 30.0, .5f)
        ), Brush()))
        val tree = Quadtree.build(strokes)
        val camera = mutableStateOf(ViewportState())
        val size = IntSize(512, 512)
        val observed = mutableListOf<ViewportState?>()
        compose.setContent {
            val viewport = camera.value
            val scope = rememberCoroutineScope()
            val coordinator = remember { RasterCoordinator(scope) }
            val images = remember { BoardImageCache(FakeImageStore(), scope, {}) }
            rememberCanvasTransform(
                boardId = 1L, images = emptyList(), imageCache = images,
                quadtree = tree, viewportState = viewport, contentTick = 0,
                allStrokes = strokes, selectedStrokeIds = emptySet(),
                onTransform = { _, _, _, _, _ -> }, coordinator = coordinator,
                mode = RasterMode.TILES, interactionState = rememberCanvasInteractionState(),
                canvasSize = size, rasterScope = scope
            )
            // A waitForIdle-only check would miss a plan published one frame late.
            SideEffect {
                observed.add(viewport.takeIf { coordinator.tiles.matches(strokes, it, size.width, size.height) })
            }
        }
        repeat(5) { step ->
            compose.runOnIdle {
                assertEquals(camera.value, observed.last())
                camera.value = ViewportState(-10.0 * step, 0.0, 1.1 + step * .25)
            }
        }
        compose.runOnIdle {
            assertEquals(camera.value, observed.last())
            assertEquals(0, observed.count { it == null })
        }
    }
}
