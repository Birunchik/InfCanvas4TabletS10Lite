package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.ui.geometry.Offset
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.testing.ViewportMockFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Тесты detectCropCorner: углы прямоугольника обрезки вычисляются по внутреннему
 * CropRect внутри отображаемой картинки (в screen-координатах).
 */
class ImageCropCornerTest {

    private fun handler(vp: ViewportState) = ImageGestureHandler(
        viewportState = { vp },
        images = { emptyList() },
        selectedImageId = { null },
        onImageSelected = {},
        onUpdateImageBounds = { _, _ -> },
        onStateChanged = {}
    )

    private fun pinnedImage(bounds: WorldBounds) = BoardImage(
        id = 1L,
        fileName = "a.webp",
        bounds = bounds,
        isPinned = true
    )

    @Test
    fun `full crop rect corners match image corners`() {
        val vp = ViewportMockFactory.viewport(scale = 1.0)
        val h = handler(vp)
        val img = pinnedImage(WorldBounds(100.0, 100.0, 200.0, 200.0))

        assertEquals(
            ImageResizeCorner.BOTTOM_RIGHT,
            h.detectCropCorner(Offset(190f, 190f), img, vp, CropRect.FULL)
        )
        assertEquals(
            ImageResizeCorner.TOP_LEFT,
            h.detectCropCorner(Offset(110f, 110f), img, vp, CropRect.FULL)
        )
    }

    @Test
    fun `inner crop rect corners are computed relative to image`() {
        val vp = ViewportMockFactory.viewport(scale = 1.0)
        val h = handler(vp)
        // Картинка screen (0..200); inner (0.5..1.0) → crop-прямоугольник (100..200).
        val img = pinnedImage(WorldBounds(0.0, 0.0, 200.0, 200.0))
        val inner = CropRect(0.5f, 0.5f, 1.0f, 1.0f)

        assertEquals(
            ImageResizeCorner.TOP_LEFT,
            h.detectCropCorner(Offset(110f, 110f), img, vp, inner)
        )
        assertEquals(
            ImageResizeCorner.BOTTOM_RIGHT,
            h.detectCropCorner(Offset(190f, 190f), img, vp, inner)
        )
        assertNull(
            "клик вне crop-прямоугольника (но внутри картинки) — не угол",
            h.detectCropCorner(Offset(50f, 50f), img, vp, inner)
        )
    }
}
