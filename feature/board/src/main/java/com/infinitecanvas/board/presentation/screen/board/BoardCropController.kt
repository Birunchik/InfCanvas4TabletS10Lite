package com.infinitecanvas.board.presentation.screen.board

import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.presentation.screen.board.controller.BoardImageController
import com.infinitecanvas.board.presentation.screen.board.controller.BoardViewportController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class BoardCropController(
    private val imageController: BoardImageController,
    private val viewportController: BoardViewportController
) {
    private val _cropMode = MutableStateFlow(false)
    val cropMode: StateFlow<Boolean> = _cropMode.asStateFlow()
    private val _cropImageId = MutableStateFlow<Long?>(null)
    val cropImageId: StateFlow<Long?> = _cropImageId.asStateFlow()
    private val _cropInnerRect = MutableStateFlow(CropRect.FULL)
    val cropInnerRect: StateFlow<CropRect> = _cropInnerRect.asStateFlow()

    fun enterCropMode() {
        val selected = imageController.selectedImageId.value ?: return
        _cropMode.value = true
        _cropImageId.value = selected
        _cropInnerRect.value = CropRect.FULL
    }

    fun updateCropRect(inner: CropRect) {
        _cropInnerRect.value = inner
    }

    fun exitCropMode(apply: Boolean) {
        val imageId = _cropImageId.value
        if (apply && imageId != null) {
            val image = imageController.images.value.firstOrNull { it.id == imageId }
            val inner = _cropInnerRect.value
            if (image != null) {
                val newCropRect = image.cropRect.composed(inner)
                val newBounds = cropBoundsFor(image, inner)
                imageController.applyCrop(imageId, newCropRect, newBounds)
            }
        }
        _cropMode.value = false
        _cropImageId.value = null
        _cropInnerRect.value = CropRect.FULL
    }

    private fun cropBoundsFor(image: BoardImage, inner: CropRect): WorldBounds {
        val vp = viewportController.viewportState.value
        val sb = if (image.isPinned) {
            image.bounds
        } else {
            WorldBounds(
                minX = vp.worldToScreenX(image.bounds.minX).toDouble(),
                minY = vp.worldToScreenY(image.bounds.minY).toDouble(),
                maxX = vp.worldToScreenX(image.bounds.maxX).toDouble(),
                maxY = vp.worldToScreenY(image.bounds.maxY).toDouble()
            )
        }
        val minX = sb.minX + inner.minU.toDouble() * sb.width
        val minY = sb.minY + inner.minV.toDouble() * sb.height
        val maxX = sb.minX + inner.maxU.toDouble() * sb.width
        val maxY = sb.minY + inner.maxV.toDouble() * sb.height
        return if (image.isPinned) {
            WorldBounds(minX, minY, maxX, maxY)
        } else {
            WorldBounds(
                minX = vp.screenToWorldX(minX.toFloat()),
                minY = vp.screenToWorldY(minY.toFloat()),
                maxX = vp.screenToWorldX(maxX.toFloat()),
                maxY = vp.screenToWorldY(maxY.toFloat())
            )
        }
    }
}
