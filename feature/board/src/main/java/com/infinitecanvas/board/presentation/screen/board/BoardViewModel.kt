package com.infinitecanvas.board.presentation.screen.board

import android.net.Uri
import com.infinitecanvas.board.presentation.canvas.LassoMode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.domain.repository.BoardRepository
import com.infinitecanvas.board.domain.spatial.ScribbleGesture
import com.infinitecanvas.board.presentation.screen.board.controller.BoardImageController
import com.infinitecanvas.board.presentation.screen.board.controller.BoardStrokeController
import com.infinitecanvas.board.presentation.screen.board.controller.BoardToolController
import com.infinitecanvas.board.presentation.screen.board.controller.BoardViewportController
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class BoardViewModel(
    private val repository: BoardRepository,
    private val thumbnailGenerator: BoardThumbnailer,
    imageStore: ImageStore,
    // Единственный источник id для штрихов/картинок. Сидируется при загрузке доски,
    // чтобы новые id шли после сохранённых (уникальность в пределах доски).
    private val idGenerator: IdGenerator,
    // Scope уровня приложения: переживает ViewModel, поэтому финальная запись
    // в onCleared может реально выполниться (viewModelScope к этому моменту отменён).
    private val applicationScope: CoroutineScope,
    private val settingsStore: AppSettingsStore,
    nowMs: () -> Long,
    // Дефолт Main.immediate сохраняет прежнее поведение: viewModelScope и так
    // работает на Main. Тесты передают StandardTestDispatcher, чтобы управлять
    // delay/дебаунсом виртуальным временем.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    private val saves = BoardSaveCoordinator(viewModelScope, applicationScope, dispatcher, nowMs, ::persist)
    private val history = BoardHistory()
    val canUndo = history.canUndo
    val canRedo = history.canRedo

    private var loadJob: Job? = null
    private var requestedBoardId: Long? = null
    private var loadedBoardId: Long? = null

    // Глобальные настройки приложения (переключаемые фичи) — читаются из store.
    private val appSettings = MutableStateFlow(AppSettings())

    // Воздушное выделение/удаление: включается только при зажатой кнопке пера.
    val airSelectDeleteEnabled: StateFlow<Boolean> = appSettings
        .map { it.airSelectDeleteEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    init {
        viewModelScope.launch(dispatcher) {
            settingsStore.settings.collect { appSettings.value = it }
        }
    }

    private val viewportController = BoardViewportController(
        onViewportChanged = { saves.scheduleAutoSave(regenerateThumbnail = false) },
        contentBounds = { contentWorldBounds() }
    )

    // onBeforeMutation вызывается ДО любой undoable-мутации и кладёт снимок «до» в
    // undoStack. Ссылки на strokeController/imageController разрешаются лениво (в момент
    // вызова), поэтому порядок инициализации свойств не важен.
    private val onBeforeMutation: () -> Unit = { recordHistory() }

    private val strokeController: BoardStrokeController = BoardStrokeController(
        scope = viewModelScope,
        idGenerator = idGenerator,
        onContentChanged = { saves.scheduleAutoSave(regenerateThumbnail = true) },
        onSelectionActivated = { imageController.clearSelection() },
        onBeforeMutation = onBeforeMutation,
        scribbleEraseEnabled = { appSettings.value.scribbleEraseEnabled }
    )

    private val imageController: BoardImageController = BoardImageController(
        imageStore = imageStore,
        scope = viewModelScope,
        idGenerator = idGenerator,
        viewportController = viewportController,
        onContentChanged = { saves.scheduleAutoSave(regenerateThumbnail = true) },
        onSelectionActivated = { strokeController.clearSelection() },
        onBeforeMutation = onBeforeMutation
    )

    private val toolController = BoardToolController(
        onClearSelectionRequested = {
            strokeController.clearSelection()
            imageController.clearSelection()
        },
        onSettingsChanged = { saves.scheduleAutoSave(regenerateThumbnail = false) }
    )

    private val crop = BoardCropController(imageController, viewportController)
    val cropMode = crop.cropMode
    val cropImageId = crop.cropImageId
    val cropInnerRect = crop.cropInnerRect

    // Название доски для верхней панели (adjustment 6).
    private val _boardTitle = MutableStateFlow("")
    val boardTitle: StateFlow<String> = _boardTitle.asStateFlow()

    // --- Проксируем StateFlow для UI без изменения публичного API ---
    val viewportState = viewportController.viewportState
    val isZoomLocked = viewportController.isZoomLocked

    val strokes = strokeController.strokes
    val selectedStrokeIds = strokeController.selectedStrokeIds
    val selectionContour = strokeController.selectionContour
    val selectionBounds = strokeController.selectionBounds
    val quadtree = strokeController.quadtree
    val contentTick = strokeController.contentTick
    val hasClipboardContent = strokeController.hasClipboardContent

    val images = imageController.images
    val selectedImageId = imageController.selectedImageId
    val hasSelectedImage = imageController.hasSelectedImage
    val isSelectedImagePinned = imageController.isSelectedImagePinned

    val activeTool = toolController.activeTool
    private val _lassoMode = MutableStateFlow(LassoMode.FREEHAND)
    val lassoMode = _lassoMode.asStateFlow()
    private val _addToSelection = MutableStateFlow(false)
    val addToSelection = _addToSelection.asStateFlow()

    fun setLassoMode(mode: LassoMode) { _lassoMode.value = mode }
    fun setAddToSelection(enabled: Boolean) { _addToSelection.value = enabled }
    val activeBrush = toolController.activeBrush
    val presetColors = toolController.presetColors
    val selectedPresetIndex = toolController.selectedPresetIndex

    // --- Жизненный цикл и сохранение доски ---
    fun openBoard(boardId: Long) {
        if (requestedBoardId == boardId && loadJob?.isActive == true) return
        loadJob?.cancel()
        if (loadedBoardId == boardId) return
        requestedBoardId = boardId
        loadJob = viewModelScope.launch(dispatcher) {
            val doc = repository.loadBoard(boardId)
            ensureActive()
            if (doc != null) {
                saves.attach(boardId)
                idGenerator.seedAtLeast(
                    maxOf(
                        doc.strokes.maxOfOrNull { it.id } ?: 0L,
                        doc.images.maxOfOrNull { it.id } ?: 0L
                    )
                )
                strokeController.setInitialStrokes(doc.strokes)
                imageController.setInitialImages(doc.images)
                viewportController.setViewport(doc.viewport)
                toolController.setInitialSettings(doc.settings)
                _boardTitle.value = doc.summary.title
                history.clear()
                loadedBoardId = boardId
            }
        }
    }

    private fun recordHistory() = history.record(currentSnapshot())

    private fun currentSnapshot() = BoardSnapshot(
        strokes = strokeController.strokes.value,
        images = imageController.images.value,
        selectedStrokeIds = strokeController.selectedStrokeIds.value,
        selectionContour = strokeController.selectionContour.value
    )

    private fun applySnapshot(snapshot: BoardSnapshot) {
        strokeController.restoreStrokes(snapshot.strokes)
        strokeController.restoreSelection(snapshot.selectedStrokeIds, snapshot.selectionContour)
        imageController.restoreImages(snapshot.images)
        saves.scheduleAutoSave(regenerateThumbnail = true)
    }

    fun undo() { history.undo(currentSnapshot())?.let(::applySnapshot) }
    fun redo() { history.redo(currentSnapshot())?.let(::applySnapshot) }

    // Лассо-выделение — undoable действие (2.2): undo возвращает предыдущее выделение,
    // redo — повторяет новое.
    fun commitLassoSelection(ids: Set<Long>, contour: List<StrokePoint> = emptyList()) {
        val current = strokeController.selectedStrokeIds.value
        val merge = addToSelection.value && current.isNotEmpty()
        if (merge && current.containsAll(ids)) return
        // Несколько раздельных контуров отображаем общей рамкой по границам штрихов.
        val nextContour = if (merge || ids.isEmpty()) emptyList() else contour
        if (current == ids && strokeController.selectionContour.value == nextContour) return
        recordHistory()
        strokeController.selectStrokes(if (merge) current + ids else ids, nextContour)
    }

    // Снапшоты снимает persist() в момент записи; flush лишь гарантирует, что
    // запись не будет отменена и не наложится на автосейв.
    fun flushSaveAndThumbnail(onFinished: (() -> Unit)? = null) =
        saves.flushSaveAndThumbnail(onFinished)

    // Единственная точка записи доски. Снимки снимаются здесь, поэтому вызывающий
    // может менять состояние параллельно. Вызывается под saveMutex.
    private suspend fun persist(boardId: Long, regenerateThumbnail: Boolean): Boolean {
        val strokesSnapshot = strokes.value
        val imagesSnapshot = images.value
        val viewportSnapshot = viewportState.value
        val settingsSnapshot = toolController.currentSettings()
        val thumbPath = if (regenerateThumbnail) {
            thumbnailGenerator.generateAndSave(
                boardId = boardId,
                strokes = strokesSnapshot,
                images = imagesSnapshot
            )
        } else {
            null
        }
        repository.saveBoardContent(
            boardId = boardId,
            strokes = strokesSnapshot,
            images = imagesSnapshot,
            viewport = viewportSnapshot,
            thumbnailPath = thumbPath,
            settings = settingsSnapshot
        )
        // Файлы удалённых картинок стираем только когда они больше не нужны истории.
        imageController.cleanupRemovedFiles(boardId, history.protectedImageFileNames(imagesSnapshot))
        return regenerateThumbnail && (thumbPath != null ||
            (strokesSnapshot.isEmpty() && imagesSnapshot.all { it.isPinned }))
    }

    // Image edits, undo and board loads replace the list. Stroke bounds are
    // immutable and already cached by the stroke controller.
    private var boundsImages: List<BoardImage>? = null
    private var boundsInk: WorldBounds? = null
    private var cachedContentBounds: WorldBounds? = null

    private fun contentWorldBounds(): WorldBounds? {
        val images = imageController.images.value
        val ink = strokeController.allStrokesBounds()
        if (images !== boundsImages || ink != boundsInk) {
            cachedContentBounds = if (images.isEmpty()) ink else combinedBounds(ink, images)
            boundsImages = images
            boundsInk = ink
        }
        return cachedContentBounds
    }

    private fun combinedBounds(ink: WorldBounds?, images: List<BoardImage>): WorldBounds? {
        var minX = ink?.minX ?: Double.POSITIVE_INFINITY
        var minY = ink?.minY ?: Double.POSITIVE_INFINITY
        var maxX = ink?.maxX ?: Double.NEGATIVE_INFINITY
        var maxY = ink?.maxY ?: Double.NEGATIVE_INFINITY
        var found = ink != null

        for (image in images) {
            if (image.isPinned) continue
            val b = image.bounds
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
            found = true
        }

        return if (found) {
            WorldBounds(minX = minX, minY = minY, maxX = maxX, maxY = maxY)
        } else {
            null
        }
    }

    // Размер и кламп идут парой: controller запоминает размер экрана (нужен вставке
    // картинок и отпину), а pinned-картинки сразу вписываются в новые границы.
    fun updateCanvasViewportSize(widthPx: Int, heightPx: Int) {
        viewportController.updateCanvasSize(widthPx, heightPx)
        imageController.clampPinnedImagesToViewport(widthPx, heightPx)
    }

    // Верх canvas скрыт шапкой и тулбаром. Для минимального зума («вся доска видна»)
    // учитываем только реально видимую часть экрана, а не весь fillMaxSize-холст.
    fun updateCanvasVisibleTop(topPx: Int) = viewportController.updateVisibleTop(topPx)

    fun onTransform(panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) =
        viewportController.onTransform(panX, panY, zoom, centroidX, centroidY)

    fun toggleZoomLock() = viewportController.toggleZoomLock()
    fun fitViewport() = viewportController.fitToCurrentCenter()

    fun nextStrokeId(): Long = idGenerator.next()

    fun createTempCameraFile(): File = imageController.createTempCameraFile()
    fun insertImageFromUri(boardId: Long, uri: Uri) {
        if (boardId > 0L && saves.currentBoardId == null) saves.attach(boardId)
        imageController.insertImageFromUri(boardId, uri)
    }

    fun selectImage(imageId: Long?) = imageController.selectImage(imageId)
    fun updateImageBounds(imageId: Long, newBounds: WorldBounds) =
        imageController.updateImageBounds(imageId, newBounds)

    fun deleteSelectedImage() = imageController.deleteSelectedImage()
    fun togglePinSelectedImage() = imageController.togglePinSelectedImage()

    fun selectBrushType(type: BrushType) = toolController.selectBrushType(type)
    fun selectEraser() = toolController.selectEraser()
    fun selectLassoTool() = toolController.selectLassoTool()
    fun selectColor(colorArgb: Int) = toolController.selectColor(colorArgb)
    fun selectPresetIndex(index: Int?) = toolController.selectPresetIndex(index)
    fun updatePresetColorAt(index: Int, newColorArgb: Int) =
        toolController.updatePresetColorAt(index, newColorArgb)

    fun pinCurrentColor(colorArgb: Int) = toolController.pinCurrentColor(colorArgb)
    fun removePresetColor(index: Int) = toolController.removePresetColor(index)
    fun setSnappedBrushSize(rawSize: Float, step: Float = 4f) =
        toolController.setSnappedBrushSize(rawSize, step)

    fun selectStrokes(ids: Set<Long>) = strokeController.selectStrokes(ids)
    fun deleteSelectedStrokes() = strokeController.deleteSelectedStrokes()
    fun moveSelectedStrokes(dx: Double, dy: Double) = strokeController.moveSelectedStrokes(dx, dy)
    fun copySelectedStrokes() = strokeController.copySelectedStrokes()
    fun pasteClipboardStrokes() = strokeController.pasteClipboardStrokes()
    fun onStrokeCommitted(stroke: Stroke): ScribbleGesture? = strokeController.onStrokeCommitted(stroke)
    fun eraseStrokesByIds(idsToRemove: Set<Long>) = strokeController.eraseStrokesByIds(idsToRemove)
    fun beginEraseSession() = strokeController.beginEraseSession()
    fun endEraseSession() = strokeController.endEraseSession()

    fun clearSelection() {
        strokeController.clearSelection()
        imageController.clearSelection()
    }

    // ── Crop ──
    fun enterCropMode() = crop.enterCropMode()
    fun updateCropRect(inner: CropRect) = crop.updateCropRect(inner)
    fun exitCropMode(apply: Boolean) = crop.exitCropMode(apply)

    override fun onCleared() {
        super.onCleared()
        saves.close()
    }
}
