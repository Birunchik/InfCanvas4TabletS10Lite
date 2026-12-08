package com.infinitecanvas.board.presentation.screen.board

import android.annotation.SuppressLint
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.domain.repository.BoardRepository
import com.infinitecanvas.board.presentation.screen.board.viewControllers.BoardImageController
import com.infinitecanvas.board.presentation.screen.board.viewControllers.BoardStrokeController
import com.infinitecanvas.board.presentation.screen.board.viewControllers.BoardToolController
import com.infinitecanvas.board.presentation.screen.board.viewControllers.BoardViewportController
import java.io.File
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

// Дебаунс автосохранения: пауза тишины после последней правки.
private val AUTO_SAVE_DEBOUNCE = 1_500L.milliseconds

// Единый снимок истории undo/redo: штрихи + картинки + выделение. Штрихи — PersistentList
// (дешёвые снапшоты), картинки — immutable список, выделение — Set. Снимок хранит ссылки,
// поэтому дёшев и не копирует геометрию.
private data class BoardSnapshot(
    val strokes: PersistentList<Stroke>,
    val images: List<BoardImage>,
    val selectedStrokeIds: Set<Long>
)

// Контроллеры — единственный источник состояния; ViewModel не держит копий
// штрихов/картинок и лишь связывает их колбэками, поэтому flush читает их снапшоты.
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
    // Дефолт Main.immediate сохраняет прежнее поведение: viewModelScope и так
    // работает на Main. Тесты передают StandardTestDispatcher, чтобы управлять
    // delay/дебаунсом виртуальным временем.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    private var currentBoardId: Long? = null
    // Один активный таймер на все правки: scheduleAutoSave отменяет предыдущий,
    // то есть это дебаунс, а не очередь последовательных записей.
    private var saveTimerJob: Job? = null
    // Запрос «перегенерировать превью» переживает схлопывание нескольких правок в один таймер.
    private var pendingThumbnailRequest: Boolean = false
    // Сериализует записи: таймер может сработать, пока предыдущая запись ещё идёт.
    private val saveMutex = Mutex()
    private var hasUnsavedChanges: Boolean = false

    // Guard от повторного openBoard той же доски.
    private val _isBoardLoadInProgress = MutableStateFlow(true)

    // Флаг «выход уже начат».
    private var isExiting: Boolean = false

    // ── Единая история undo/redo ──
    private val undoStack = ArrayDeque<BoardSnapshot>()
    private val redoStack = ArrayDeque<BoardSnapshot>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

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
        onViewportChanged = { scheduleAutoSave(regenerateThumbnail = false) },
        contentBounds = { contentWorldBounds() }
    )

    // onBeforeMutation вызывается ДО любой undoable-мутации и кладёт снимок «до» в
    // undoStack. Ссылки на strokeController/imageController разрешаются лениво (в момент
    // вызова), поэтому порядок инициализации свойств не важен.
    private val onBeforeMutation: () -> Unit = { recordHistory() }

    private val strokeController: BoardStrokeController = BoardStrokeController(
        scope = viewModelScope,
        idGenerator = idGenerator,
        onContentChanged = { scheduleAutoSave(regenerateThumbnail = true) },
        onSelectionActivated = { imageController.clearSelection() },
        onBeforeMutation = onBeforeMutation,
        scribbleEraseEnabled = { appSettings.value.scribbleEraseEnabled }
    )

    private val imageController: BoardImageController = BoardImageController(
        imageStore = imageStore,
        scope = viewModelScope,
        idGenerator = idGenerator,
        viewportController = viewportController,
        onContentChanged = { scheduleAutoSave(regenerateThumbnail = true) },
        onSelectionActivated = { strokeController.clearSelection() },
        onBeforeMutation = onBeforeMutation
    )

    private val toolController = BoardToolController(
        onClearSelectionRequested = {
            strokeController.clearSelection()
            imageController.clearSelection()
        },
        onSettingsChanged = { scheduleAutoSave(regenerateThumbnail = false) }
    )

    // ── Crop-режим (неразрушающая обрезка) ──
    private val _cropMode = MutableStateFlow(false)
    val cropMode: StateFlow<Boolean> = _cropMode.asStateFlow()
    private val _cropImageId = MutableStateFlow<Long?>(null)
    val cropImageId: StateFlow<Long?> = _cropImageId.asStateFlow()
    private val _cropInnerRect = MutableStateFlow(CropRect.FULL)
    val cropInnerRect: StateFlow<CropRect> = _cropInnerRect.asStateFlow()

    // Название доски для верхней панели (adjustment 6).
    private val _boardTitle = MutableStateFlow("")
    val boardTitle: StateFlow<String> = _boardTitle.asStateFlow()

    // --- Проксируем StateFlow для UI без изменения публичного API ---
    val viewportState = viewportController.viewportState
    val isZoomLocked = viewportController.isZoomLocked

    // Только масштаб — для BoardScreen (перерисовка только при zoom, не при pan).
    val zoomScale: StateFlow<Double> = viewportState
        .map { it.scale }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1.0)

    val strokes = strokeController.strokes
    val selectedStrokeIds = strokeController.selectedStrokeIds
    val selectionBounds = strokeController.selectionBounds
    val quadtree = strokeController.quadtree
    val contentTick = strokeController.contentTick
    val hasClipboardContent = strokeController.hasClipboardContent

    val images = imageController.images
    val selectedImageId = imageController.selectedImageId
    val hasSelectedImage = imageController.hasSelectedImage
    val isSelectedImagePinned = imageController.isSelectedImagePinned

    val activeTool = toolController.activeTool
    val activeBrush = toolController.activeBrush
    val presetColors = toolController.presetColors
    val selectedPresetIndex = toolController.selectedPresetIndex

    // --- Жизненный цикл и сохранение доски ---
    fun openBoard(boardId: Long) {
        if (currentBoardId == boardId && !_isBoardLoadInProgress.value) return
        viewModelScope.launch(dispatcher) {
            _isBoardLoadInProgress.value = true
            val doc = repository.loadBoard(boardId)
            if (doc != null) {
                currentBoardId = boardId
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
                clearHistory()
                hasUnsavedChanges = false
            }
            _isBoardLoadInProgress.value = false
        }
    }

    private fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        _canUndo.value = false
        _canRedo.value = false
    }

    // ── История ──
    private fun recordHistory() {
        val snapshot = BoardSnapshot(
            strokes = strokeController.strokes.value,
            images = imageController.images.value,
            selectedStrokeIds = strokeController.selectedStrokeIds.value
        )
        if (undoStack.size >= MAX_HISTORY) {
            undoStack.removeFirst()
        }
        undoStack.addLast(snapshot)
        redoStack.clear()
        _canUndo.value = true
        _canRedo.value = false
    }

    private fun currentSnapshot() = BoardSnapshot(
        strokes = strokeController.strokes.value,
        images = imageController.images.value,
        selectedStrokeIds = strokeController.selectedStrokeIds.value
    )

    private fun applySnapshot(snapshot: BoardSnapshot) {
        strokeController.restoreStrokes(snapshot.strokes)
        strokeController.restoreSelection(snapshot.selectedStrokeIds)
        imageController.restoreImages(snapshot.images)
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(currentSnapshot())
        val previous = undoStack.removeLast()
        applySnapshot(previous)
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = true
        scheduleAutoSave(regenerateThumbnail = true)
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(currentSnapshot())
        val next = redoStack.removeLast()
        applySnapshot(next)
        _canUndo.value = true
        _canRedo.value = redoStack.isNotEmpty()
        scheduleAutoSave(regenerateThumbnail = true)
    }

    // Лассо-выделение — undoable действие (2.2): undo возвращает предыдущее выделение,
    // redo — повторяет новое.
    fun commitLassoSelection(ids: Set<Long>) {
        val current = strokeController.selectedStrokeIds.value
        if (current == ids) return
        recordHistory()
        strokeController.selectStrokes(ids)
    }

    // Снапшоты снимает persist() в момент записи; flush лишь гарантирует, что
    // запись не будет отменена и не наложится на автосейв.
    fun flushSaveAndThumbnail(onFinished: (() -> Unit)? = null) {
        val boardId = currentBoardId ?: run {
            onFinished?.invoke()
            return
        }
        if (isExiting) {
            onFinished?.invoke()
            return
        }
        isExiting = true

        saveTimerJob?.cancel()

        viewModelScope.launch(dispatcher) {
            withContext(NonCancellable) {
                saveMutex.withLock {
                    persist(boardId = boardId, regenerateThumbnail = true)
                }
            }
            onFinished?.invoke()
        }
    }

    // Единственная точка записи доски. Снимки снимаются здесь, поэтому вызывающий
    // может менять состояние параллельно. Вызывается под saveMutex.
    private suspend fun persist(boardId: Long, regenerateThumbnail: Boolean) {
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
        imageController.cleanupRemovedFiles(boardId, protectedImageFileNames(imagesSnapshot))
        hasUnsavedChanges = false
    }

    private fun protectedImageFileNames(currentImages: List<BoardImage>): Set<String> {
        val protected = HashSet<String>()
        currentImages.forEach { protected.add(it.fileName) }
        undoStack.forEach { snapshot -> snapshot.images.forEach { protected.add(it.fileName) } }
        redoStack.forEach { snapshot -> snapshot.images.forEach { protected.add(it.fileName) } }
        return protected
    }

    private fun scheduleAutoSave(regenerateThumbnail: Boolean) {
        val boardId = currentBoardId ?: return
        hasUnsavedChanges = true
        pendingThumbnailRequest = pendingThumbnailRequest || regenerateThumbnail
        saveTimerJob?.cancel()
        saveTimerJob = viewModelScope.launch(dispatcher) {
            delay(AUTO_SAVE_DEBOUNCE)
            val wantThumbnail = pendingThumbnailRequest
            pendingThumbnailRequest = false
            withContext(NonCancellable) {
                saveMutex.withLock {
                    persist(boardId = boardId, regenerateThumbnail = wantThumbnail)
                }
            }
        }
    }

    // Границы всего содержимого доски в world-координатах — вход для динамического
    // минимума зума. Штрихи приходят из кэшированного объединения контроллера,
    // картинки добавляем здесь: их обычно немного. Pinned-картинки пропускаем —
    // их bounds хранятся в экранных px и от масштаба холста не зависят.
    private fun contentWorldBounds(): WorldBounds? {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var found = false

        val strokesBounds = strokeController.allStrokesBounds()
        if (strokesBounds != null) {
            minX = strokesBounds.minX
            minY = strokesBounds.minY
            maxX = strokesBounds.maxX
            maxY = strokesBounds.maxY
            found = true
        }

        for (image in imageController.images.value) {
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
        if (boardId > 0L && currentBoardId == null) currentBoardId = boardId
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
    fun onStrokeCommitted(stroke: Stroke) = strokeController.onStrokeCommitted(stroke)
    fun eraseStrokesByIds(idsToRemove: Set<Long>) = strokeController.eraseStrokesByIds(idsToRemove)
    fun beginEraseSession() = strokeController.beginEraseSession()
    fun endEraseSession() = strokeController.endEraseSession()

    fun clearSelection() {
        strokeController.clearSelection()
        imageController.clearSelection()
    }

    // ── Crop ──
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

    @SuppressLint("EmptySuperCall")
    override fun onCleared() {
        super.onCleared()
        val boardId = currentBoardId
        if (boardId == null || !hasUnsavedChanges || isExiting) return
        applicationScope.launch {
            saveMutex.withLock {
                persist(boardId = boardId, regenerateThumbnail = true)
            }
        }
    }

    private companion object {
        const val MAX_HISTORY = 40
    }
}
