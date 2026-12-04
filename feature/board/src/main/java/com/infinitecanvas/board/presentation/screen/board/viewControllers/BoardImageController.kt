package com.infinitecanvas.board.presentation.screen.board.viewControllers

import android.net.Uri
import android.util.Log
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.port.ImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.min

// Инвариант: bounds pinned-картинок — в screen-координатах, остальных — в world.
// Любая работа с bounds обязана сначала смотреть на isPinned.
internal class BoardImageController(
    private val imageStore: ImageStore,
    private val scope: CoroutineScope,
    private val idGenerator: IdGenerator,
    private val viewportController: BoardViewportController,
    private val onContentChanged: () -> Unit,
    private val onSelectionActivated: () -> Unit,
    private val onBeforeMutation: () -> Unit
) {
    private val _images = MutableStateFlow<List<BoardImage>>(emptyList())
    val images: StateFlow<List<BoardImage>> = _images.asStateFlow()

    private val _selectedImageId = MutableStateFlow<Long?>(null)
    val selectedImageId: StateFlow<Long?> = _selectedImageId.asStateFlow()

    val hasSelectedImage: StateFlow<Boolean> = _selectedImageId
        .map { it != null }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    val isSelectedImagePinned: StateFlow<Boolean> = combine(
        _images,
        _selectedImageId
    ) { list, selId ->
        selId != null && list.firstOrNull { it.id == selId }?.isPinned == true
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    // Файлы, убранные из модели удалением картинки, но ещё не стёртые с диска:
    // физическое удаление откладывается, пока картинка может вернуться через undo/redo.
    private val removedFileNames = mutableSetOf<String>()

    /**
     * Инициализирует список изображений при открытии доски.
     * Автоматически прижимает pinned-картинки к границам экрана текущего устройства.
     */
    fun setInitialImages(images: List<BoardImage>) {
        _images.value = images
        _selectedImageId.value = null
        removedFileNames.clear()
        clampPinnedImagesToViewport(
            viewportController.canvasWidthPx,
            viewportController.canvasHeightPx
        )
    }

    /** Восстанавливает список картинок из снапшота истории (undo/redo). */
    fun restoreImages(images: List<BoardImage>) {
        _images.value = images
        _selectedImageId.value = null
    }

    /**
     * Гарантирует, что закреплённые (pinned) изображения остаются видимыми на экране при изменении
     * размера контейнера или повороте устройства.
     *
     * Сначала пропорционально вписывает размеры в границы viewport с отступом 16 px,
     * затем прижимает левый верхний угол к экранным координатам.
     */
    fun clampPinnedImagesToViewport(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val maxW = widthPx.toDouble()
        val maxH = heightPx.toDouble()
        val margin = 16.0

        var changed = false
        _images.update { list ->
            list.map { img ->
                if (!img.isPinned) return@map img
                var w = img.width.coerceAtLeast(1.0)
                var h = img.height.coerceAtLeast(1.0)

                val allowedW = (maxW - margin * 2).coerceAtLeast(80.0)
                val allowedH = (maxH - margin * 2).coerceAtLeast(80.0)
                if (w > allowedW || h > allowedH) {
                    val scale = min(allowedW / w, allowedH / h)
                    w *= scale
                    h *= scale
                }

                val clampedMinX = img.bounds.minX.coerceIn(0.0, (maxW - w).coerceAtLeast(0.0))
                val clampedMinY = img.bounds.minY.coerceIn(0.0, (maxH - h).coerceAtLeast(0.0))
                val newBounds = WorldBounds(
                    minX = clampedMinX,
                    minY = clampedMinY,
                    maxX = clampedMinX + w,
                    maxY = clampedMinY + h
                )
                if (newBounds != img.bounds) {
                    changed = true
                    img.copy(bounds = newBounds)
                } else {
                    img
                }
            }
        }
        if (changed) {
            onContentChanged()
        }
    }

    /** Создает временный файл во внешнем хранилище кэша для снимка камеры. */
    fun createTempCameraFile(): File = imageStore.createTempCameraFile()

    /**
     * Импортирует изображение из [Uri] во внутреннее хранилище доски и вставляет его по центру экрана.
     * Размер картинки рассчитывается как 45% от ширины экрана с учётом текущего зума.
     */
    fun insertImageFromUri(boardId: Long, uri: Uri) {
        if (boardId <= 0L) return
        scope.launch {
            val imported = imageStore.importFromUri(boardId, uri)
            if (imported == null) {
                Log.e("BoardImageController", "Failed to import image from uri: $uri")
                return@launch
            }
            val vp = viewportController.viewportState.value
            val widthPx = viewportController.canvasWidthPx
            val heightPx = viewportController.canvasHeightPx

            val centerWorldX = vp.screenToWorldX(widthPx * 0.5f)
            val centerWorldY = vp.screenToWorldY(heightPx * 0.5f)

            val desiredScreenWidth = widthPx * 0.45
            val scaleFactor = (desiredScreenWidth / imported.widthPx.coerceAtLeast(1))
                .coerceAtMost(1.0)
            val worldW = (imported.widthPx * scaleFactor) / vp.scale.coerceAtLeast(0.15)
            val worldH = (imported.heightPx * scaleFactor) / vp.scale.coerceAtLeast(0.15)

            val newImage = BoardImage(
                id = idGenerator.next(),
                fileName = imported.fileName,
                bounds = WorldBounds(
                    minX = centerWorldX - worldW * 0.5,
                    minY = centerWorldY - worldH * 0.5,
                    maxX = centerWorldX + worldW * 0.5,
                    maxY = centerWorldY + worldH * 0.5
                )
            )
            _images.update { it + newImage }
            _selectedImageId.value = newImage.id
            onSelectionActivated()
            onContentChanged()
        }
    }

    /** Выделяет указанное изображение по ID. */
    fun selectImage(imageId: Long?) {
        _selectedImageId.value = imageId
        if (imageId != null) {
            onSelectionActivated()
        }
    }

    /** Снимает выделение с текущего изображения. */
    fun clearSelection() {
        _selectedImageId.value = null
    }

    /**
     * Переключает режим закрепления (Pin) выбранного изображения.
     *
     * > [!NOTE]
     * > **Инвариант системы координат**:
     * > - При пине (`isPinned = true`): bounds пересчитываются из мировых координат в экранные (`worldToScreen`).
     * > - При отпине (`isPinned = false`): bounds пересчитываются из экранных координат в мировые (`screenToWorld`).
     */
    fun togglePinSelectedImage() {
        val targetId = _selectedImageId.value ?: return
        val vp = viewportController.viewportState.value

        _images.update { list ->
            list.map { img ->
                if (img.id != targetId) return@map img
                if (!img.isPinned) {
                    val screenBounds = WorldBounds(
                        minX = vp.worldToScreenX(img.bounds.minX).toDouble(),
                        minY = vp.worldToScreenY(img.bounds.minY).toDouble(),
                        maxX = vp.worldToScreenX(img.bounds.maxX).toDouble(),
                        maxY = vp.worldToScreenY(img.bounds.maxY).toDouble()
                    )
                    img.copy(bounds = screenBounds, isPinned = true)
                } else {
                    val worldBounds = WorldBounds(
                        minX = vp.screenToWorldX(img.bounds.minX.toFloat()),
                        minY = vp.screenToWorldY(img.bounds.minY.toFloat()),
                        maxX = vp.screenToWorldX(img.bounds.maxX.toFloat()),
                        maxY = vp.screenToWorldY(img.bounds.maxY.toFloat())
                    )
                    img.copy(bounds = worldBounds, isPinned = false)
                }
            }
        }
        clampPinnedImagesToViewport(
            viewportController.canvasWidthPx,
            viewportController.canvasHeightPx
        )
        onContentChanged()
    }

    /** Обновляет границы (bounds) изображения при перетаскивании или изменении размера. */
    fun updateImageBounds(imageId: Long, newBounds: WorldBounds) {
        _images.update { list ->
            list.map { img -> if (img.id == imageId) img.resized(newBounds) else img }
        }
        onContentChanged()
    }

    /**
     * Применяет результат неразрушающей обрезки: [newCropRect] — нормализованный
     * (0..1) прямоугольник исходного битмапа, [newBounds] — новые bounds картинки
     * (совпадают с прямоугольником обрезки на экране).
     */
    fun applyCrop(imageId: Long, newCropRect: CropRect, newBounds: WorldBounds) {
        _images.update { list ->
            list.map { img -> if (img.id == imageId) img.cropped(newCropRect).resized(newBounds) else img }
        }
        onContentChanged()
    }

    /**
     * Удаляет выделенное изображение из списка и модели.
     * Файл на диске стирается отложенно (через [cleanupRemovedFiles]), чтобы действие можно было отменить (Undo).
     */
    fun deleteSelectedImage() {
        val targetId = _selectedImageId.value ?: return
        val target = _images.value.firstOrNull { it.id == targetId } ?: return

        onBeforeMutation()
        _images.update { list -> list.filterNot { it.id == targetId } }
        removedFileNames += target.fileName
        _selectedImageId.value = null
        onContentChanged()
    }

    /** Удаляет с диска файлы, которые больше не нужны ни текущей модели, ни истории. */
    suspend fun cleanupRemovedFiles(boardId: Long, protectedFileNames: Set<String>) {
        if (boardId <= 0L) return
        val toDelete = removedFileNames.filter { it !in protectedFileNames }
        for (name in toDelete) {
            imageStore.delete(boardId, name)
        }
        removedFileNames.removeAll(toDelete.toSet())
    }
}