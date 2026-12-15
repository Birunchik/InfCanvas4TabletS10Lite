package com.infinitecanvas.board.presentation.canvas.renderer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.canvas.CanvasGestureHandler

// Всё в screen-space и после withTransform: оверлеи не должны масштабироваться,
// поэтому world→screen считаем вручную и не переиспользуем трансформ холста.
//
// Цвета — топ-левел val: Color — value-класс, но создание на каждом кадре
// всё равно work; выносим, чтобы draw-фаза их не конструировала.
private val ColorSelectionBlue = Color(0xFF1B6EF3)
private val ColorSelectionFill = Color(0x141B6EF3)
private val ColorEraserCursor = Color(0x33838383)
private val ColorEraserCursorBorder = Color(0xFF6E6E6E)
private val ColorCropDim = Color(0x66000000)
private val ColorLassoCursorFill = Color(0x1A1B6EF3)
private val ColorLassoCursorBorder = Color(0xFF1B6EF3)

internal fun DrawScope.drawScreenOverlays(
    viewportState: ViewportState,
    gestureHandler: CanvasGestureHandler,
    selectedImageId: Long?,
    images: List<BoardImage>,
    selectionBounds: WorldBounds?,
    selectedStrokeIds: Set<Long>,
    cropMode: Boolean,
    cropImageId: Long?,
    cropInnerRect: CropRect,
    screenDashEffect: PathEffect,
    outline: SelectionOutline,
    dragDx: Double,
    dragDy: Double,
    imageHandleCorners: FloatArray
) {
    // 1. HUD выделенной фотографии (рамка + маркеры). В crop-режиме вместо неё
    // рисуется crop-рамка (ниже), поэтому обычный HUD выделения скрываем.
    if (selectedImageId != null && !cropMode) {
        val selImg = images.firstOrNull { it.id == selectedImageId }
        if (selImg != null) {
            val b = if (gestureHandler.previewImageId == selImg.id &&
                gestureHandler.previewImageBounds != null
            ) {
                gestureHandler.previewImageBounds!!
            } else {
                selImg.bounds
            }
            // Pinned-bounds уже в screen px, обычные — в world: поэтому worldToScreen только для незакреплённых.
            val left = if (selImg.isPinned) b.minX.toFloat() else viewportState.worldToScreenX(b.minX)
            val top = if (selImg.isPinned) b.minY.toFloat() else viewportState.worldToScreenY(b.minY)
            val right = if (selImg.isPinned) b.maxX.toFloat() else viewportState.worldToScreenX(b.maxX)
            val bottom = if (selImg.isPinned) b.maxY.toFloat() else viewportState.worldToScreenY(b.maxY)

            drawRect(
                color = ColorSelectionBlue,
                topLeft = Offset(left, top),
                size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                style = Stroke(width = 2.dp.toPx())
            )

            // Углы пишем в переданный буфер вместо listOf(Offset...): см. KDoc параметра.
            imageHandleCorners[0] = left
            imageHandleCorners[1] = top
            imageHandleCorners[2] = right
            imageHandleCorners[3] = top
            imageHandleCorners[4] = left
            imageHandleCorners[5] = bottom
            imageHandleCorners[6] = right
            imageHandleCorners[7] = bottom

            val handleRadius = 7.dp.toPx()
            val handleStroke = 2.5.dp.toPx()
            var i = 0
            while (i < imageHandleCorners.size) {
                val cornerOffset = Offset(imageHandleCorners[i], imageHandleCorners[i + 1])
                drawCircle(color = Color.White, radius = handleRadius, center = cornerOffset)
                drawCircle(
                    color = ColorSelectionBlue,
                    radius = handleRadius,
                    center = cornerOffset,
                    style = Stroke(width = handleStroke)
                )
                i += 2
            }
        }
    }

    // 2. HUD лассо-выделения штрихов
    if (selectedStrokeIds.isNotEmpty() && gestureHandler.selectedContour.size >= 3) {
        drawIntoCanvas {
            outline.drawContour(it.nativeCanvas, gestureHandler.selectedContour, viewportState, dragDx, dragDy)
        }
    } else if (selectionBounds != null && selectedStrokeIds.isNotEmpty()) {
        // К bounds прибавляем текущий драг: модель ещё не обновлена, а рамка должна ехать вместе со штрихами.
        val left = viewportState.worldToScreenX(selectionBounds.minX + dragDx)
        val top = viewportState.worldToScreenY(selectionBounds.minY + dragDy)
        val right = viewportState.worldToScreenX(selectionBounds.maxX + dragDx)
        val bottom = viewportState.worldToScreenY(selectionBounds.maxY + dragDy)
        val boxSize = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f))

        drawRect(
            color = ColorSelectionFill,
            topLeft = Offset(left, top),
            size = boxSize
        )
        drawIntoCanvas {
            outline.draw(it.nativeCanvas, left, top, right, bottom, size.width, size.height)
        }
    }

    // 3. Crop-рамка (модальный режим обрезки): затемняем область вне выбранного прямоугольника,
    // рисуем рамку и угловые маркеры.
    if (cropMode && cropImageId != null) {
        val cropImg = images.firstOrNull { it.id == cropImageId }
        if (cropImg != null) {
            val left = if (cropImg.isPinned) cropImg.bounds.minX.toFloat() else viewportState.worldToScreenX(cropImg.bounds.minX)
            val top = if (cropImg.isPinned) cropImg.bounds.minY.toFloat() else viewportState.worldToScreenY(cropImg.bounds.minY)
            val right = if (cropImg.isPinned) cropImg.bounds.maxX.toFloat() else viewportState.worldToScreenX(cropImg.bounds.maxX)
            val bottom = if (cropImg.isPinned) cropImg.bounds.maxY.toFloat() else viewportState.worldToScreenY(cropImg.bounds.maxY)

            val width = right - left
            val height = bottom - top
            val cropLeft = left + cropInnerRect.minU * width
            val cropTop = top + cropInnerRect.minV * height
            val cropRight = left + cropInnerRect.maxU * width
            val cropBottom = top + cropInnerRect.maxV * height

            // Затемнение вне прямоугольника обрезки (4 полосы).
            drawRect(ColorCropDim, Offset(left, top), Size(width, (cropTop - top).coerceAtLeast(0f)))
            drawRect(ColorCropDim, Offset(left, cropBottom), Size(width, (bottom - cropBottom).coerceAtLeast(0f)))
            drawRect(ColorCropDim, Offset(left, cropTop), Size((cropLeft - left).coerceAtLeast(0f), (cropBottom - cropTop).coerceAtLeast(0f)))
            drawRect(ColorCropDim, Offset(cropRight, cropTop), Size((right - cropRight).coerceAtLeast(0f), (cropBottom - cropTop).coerceAtLeast(0f)))

            // Рамка области обрезки.
            drawRect(
                color = ColorSelectionBlue,
                topLeft = Offset(cropLeft, cropTop),
                size = Size((cropRight - cropLeft).coerceAtLeast(1f), (cropBottom - cropTop).coerceAtLeast(1f)),
                style = Stroke(width = 2.dp.toPx())
            )

            val handleRadius = 7.dp.toPx()
            val handleStroke = 2.5.dp.toPx()
            val corners = floatArrayOf(
                cropLeft, cropTop,
                cropRight, cropTop,
                cropLeft, cropBottom,
                cropRight, cropBottom
            )
            var i = 0
            while (i < corners.size) {
                val cornerOffset = Offset(corners[i], corners[i + 1])
                drawCircle(color = Color.White, radius = handleRadius, center = cornerOffset)
                drawCircle(
                    color = ColorSelectionBlue,
                    radius = handleRadius,
                    center = cornerOffset,
                    style = Stroke(width = handleStroke)
                )
                i += 2
            }
        }
    }

    // 4. Курсор ластика
    val cursor = gestureHandler.eraserScreenPos
    if (cursor != null) {
        val radius = gestureHandler.eraserScreenRadius
        drawCircle(color = ColorEraserCursor, radius = radius, center = cursor)
        drawCircle(
            color = ColorEraserCursorBorder,
            radius = radius,
            center = cursor,
            style = Stroke(width = 2f)
        )
    }

    // 5. Курсор лассо — пунктирный кружок, подобный ластику.
    val lassoCursor = gestureHandler.lassoScreenPos
    if (lassoCursor != null) {
        drawCircle(color = ColorLassoCursorFill, radius = LassoCursorRadiusPx, center = lassoCursor)
        drawCircle(
            color = ColorLassoCursorBorder,
            radius = LassoCursorRadiusPx,
            center = lassoCursor,
            style = Stroke(width = 2f, pathEffect = screenDashEffect)
        )
    }
}

private const val LassoCursorRadiusPx = 12f
