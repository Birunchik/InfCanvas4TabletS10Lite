package com.infinitecanvas.board.presentation.canvas.raster

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.BoardImageCache
import com.infinitecanvas.board.presentation.canvas.geometry.StrokeGeometryCache
import com.infinitecanvas.board.presentation.canvas.renderer.GridLines
import com.infinitecanvas.board.presentation.canvas.renderer.drawBatchedWorldGrid
import com.infinitecanvas.board.presentation.canvas.renderer.drawBoardImage
import com.infinitecanvas.board.presentation.canvas.renderer.drawStrokeLayers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

// До 48 МБ ARGB. При отдалении возвращаем разрешение 1:1, при приближении сохраняем экранное.
private const val MAX_PIXELS = 12_000_000
private const val MAX_SIDE = 8192

internal fun screenshotSize(rect: IntRect, zoom: Double): IntSize {
    val factor = minOf(
        maxOf(1.0, 1.0 / zoom),
        MAX_SIDE.toDouble() / maxOf(rect.width, rect.height),
        sqrt(MAX_PIXELS.toDouble() / rect.width / rect.height)
    )
    return IntSize(
        (rect.width * factor).roundToInt().coerceAtLeast(1),
        (rect.height * factor).roundToInt().coerceAtLeast(1)
    )
}

internal suspend fun renderScreenshot(
    rect: IntRect,
    viewport: ViewportState,
    quadtree: Quadtree,
    boardId: Long,
    images: List<BoardImage>,
    imageCache: BoardImageCache,
    background: Color,
    grid: Color
): ImageBitmap {
    val area = viewport.worldBoundsOf(
        rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat()
    )
    // Quadtree принадлежит UI. В фон передаём только снимок попавших в область штрихов.
    val strokes = ArrayList<Stroke>()
    quadtree.query(area, strokes)
    val pixels = screenshotSize(rect, viewport.scale)
    // На очень узкой рамке округление короткой стороны не должно сдвигать длинную.
    val pinScale = maxOf(pixels.width, pixels.height).toDouble() / maxOf(rect.width, rect.height)
    val scale = pinScale * viewport.scale
    val camera = ViewportState(-area.minX * scale, -area.minY * scale, scale)
    val photos = images.filter {
        if (it.isPinned) it.bounds.intersects(
            rect.left.toDouble(), rect.top.toDouble(), rect.right.toDouble(), rect.bottom.toDouble()
        ) else it.bounds.intersects(area)
    }.map { it to imageCache.cached(boardId, it.fileName) }

    return withContext(Dispatchers.Default) {
        strokes.sortBy { it.id }
        val bitmap = ImageBitmap(pixels.width, pixels.height)
        val size = Size(pixels.width.toFloat(), pixels.height.toFloat())
        fun DrawScope.drawPhotos(pinned: Boolean) {
            for ((photo, fallback) in photos) {
                if (photo.isPinned != pinned) continue
                val ratio = if (pinned) pinScale else scale
                val source = imageCache.decodeForExport(boardId, photo, ratio) ?: fallback ?: continue
                val b = photo.bounds
                drawBoardImage(
                    source, photo.cropRect,
                    (b.minX - (if (pinned) rect.left.toDouble() else area.minX)) * ratio,
                    (b.minY - (if (pinned) rect.top.toDouble() else area.minY)) * ratio,
                    (b.width * ratio).toFloat(), (b.height * ratio).toFloat()
                )
            }
        }
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
            drawRect(background)
            drawBatchedWorldGrid(camera, area.minX, area.minY, area.maxX, area.maxY,
                size.width, size.height, grid, GridLines())
            drawPhotos(pinned = false)
            withTransform({
                translate(camera.offsetX.toFloat(), camera.offsetY.toFloat())
                scale(camera.scale.toFloat(), camera.scale.toFloat(), Offset.Zero)
            }) {
                // На снимке не отбрасываем мелкие штрихи по экранному бюджету кадра.
                drawStrokeLayers(strokes, StrokeGeometryCache(maxEntries = 1), minScreenSizePx = 0f)
            }
            drawPhotos(pinned = true)
        }
        bitmap
    }
}
