package com.infinitecanvas.board.presentation.canvas

import android.annotation.SuppressLint
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CancellationException
import com.infinitecanvas.board.presentation.canvas.raster.renderScreenshot
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.gestures.canvasGestures
import com.infinitecanvas.board.presentation.canvas.gestures.rememberCanvasGestureHandler
import com.infinitecanvas.board.presentation.canvas.raster.RasterCoordinator
import com.infinitecanvas.board.presentation.canvas.raster.worldBoundsOf
import com.infinitecanvas.board.presentation.canvas.renderer.DynamicCanvasLayer
import com.infinitecanvas.board.presentation.canvas.renderer.StaticCanvasLayer
import com.infinitecanvas.board.presentation.canvas.renderer.rememberCanvasRenderState

enum class LassoMode { FREEHAND, RECTANGLE, SCREENSHOT }

/** Статическая сцена и динамические элементы рисуются в отдельных слоях. */
@Composable
fun InfiniteCanvasView(
    quadtree: Quadtree,
    boardId: Long,
    viewportState: ViewportState,
    images: List<BoardImage>,
    selectedImageId: Long?,
    imageCache: BoardImageCache,
    imageLoadTick: Int = 0,
    contentTick: Int = 0,
    allStrokes: List<Stroke> = emptyList(),
    activeTool: CanvasTool,
    activeBrush: Brush,
    selectedStrokeIds: Set<Long>,
    selectionBounds: WorldBounds?,
    selectionContour: List<StrokePoint> = emptyList(),
    isZoomLocked: Boolean = false,
    allowFingerDrawing: Boolean = false,
    cropMode: Boolean = false,
    cropImageId: Long? = null,
    cropInnerRect: CropRect = CropRect.FULL,
    airSelectDeleteEnabled: Boolean = true,
    onCanvasViewportSizeChanged: (widthPx: Int, heightPx: Int) -> Unit,
    /**
     * Источник id для коммитимого штриха — обязателен намеренно.
     *
     * Порядок наложения штрихов держится на `id` (сортировка в draw-фазе), поэтому
     * значения обязаны быть уникальными и монотонными. Дефолт с `System.nanoTime()`
     * давал бы вызывающему молчаливо неверный контракт; в приложении сюда приходит
     * генератор доски (`BoardViewModel.nextStrokeId`).
     */
    nextStrokeId: () -> Long,
    onStrokeCommitted: (Stroke) -> Unit,
    onEraseStrokes: (Set<Long>) -> Unit,
    onStrokesSelected: (Set<Long>) -> Unit,
    onLassoSelectionCommitted: (Set<Long>, List<StrokePoint>) -> Unit,
    onMoveSelectedStrokes: (dx: Double, dy: Double) -> Unit,
    onImageSelected: (Long?) -> Unit,
    onUpdateImageBounds: (imageId: Long, newBounds: WorldBounds) -> Unit,
    onCropRectChanged: (CropRect) -> Unit,
    onEraseSessionBegin: () -> Unit,
    onEraseSessionEnd: () -> Unit,
    onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    backgroundColor: Color = Color(0xFFF8F9FA),
    gridColor: Color = Color(0xFFE0E3E7),
    lassoMode: LassoMode = LassoMode.FREEHAND,
    onScreenshot: (ImageBitmap?) -> Unit = {}
) {
    val renderState = rememberCanvasRenderState()
    val interactionState = rememberCanvasInteractionState()
    val rasterScope = rememberCoroutineScope()
    val coordinator = remember(boardId) { RasterCoordinator(rasterScope) }
    val dragBackground = coordinator.drag
    val releaseGrace = coordinator.grace
    val mode = coordinator.mode(allStrokes, viewportState.scale)

    // Размер холста нужен префетчу растров — держим его в state, а не только в draw-фазе.
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val visibleBounds = remember(viewportState, canvasSize) {
        viewportState.worldBoundsOf(0f, 0f, canvasSize.width.toFloat(), canvasSize.height.toFloat())
    }
    val onTransformDebounced = rememberCanvasTransform(
        boardId = boardId,
        images = images,
        imageCache = imageCache,
        quadtree = quadtree,
        viewportState = viewportState,
        contentTick = contentTick,
        allStrokes = allStrokes,
        selectedStrokeIds = selectedStrokeIds,
        onTransform = onTransform,
        coordinator = coordinator,
        mode = mode,
        interactionState = interactionState,
        canvasSize = canvasSize,
        rasterScope = rasterScope
    )

    var capture by remember(boardId) { mutableStateOf<IntRect?>(null) }
    val screenshotResult by rememberUpdatedState(onScreenshot)
    LaunchedEffect(boardId, capture) {
        val rect = capture ?: return@LaunchedEffect
        val bitmap = try {
            renderScreenshot(rect, viewportState, quadtree, boardId, images, imageCache, backgroundColor, gridColor)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        capture = null
        screenshotResult(bitmap)
    }

    val gestureHandler = rememberCanvasGestureHandler(
        lassoMode = lassoMode,
        onCapture = { if (capture == null) capture = it },
        viewportState = viewportState,
        activeTool = activeTool,
        activeBrush = activeBrush,
        selectedStrokeIds = selectedStrokeIds,
        selectionBounds = selectionBounds,
        selectionContour = selectionContour,
        images = images,
        selectedImageId = selectedImageId,
        quadtree = quadtree,
        isZoomLocked = isZoomLocked,
        allowFingerDrawing = allowFingerDrawing,
        cropMode = cropMode,
        cropImageId = cropImageId,
        cropInnerRect = cropInnerRect,
        airSelectDeleteEnabled = airSelectDeleteEnabled,
        renderState = renderState,
        interactionState = interactionState,
        nextStrokeId = nextStrokeId,
        onStrokeCommitted = onStrokeCommitted,
        onEraseStrokes = onEraseStrokes,
        onStrokesSelected = onStrokesSelected,
        onLassoSelectionCommitted = onLassoSelectionCommitted,
        onMoveSelectedStrokes = onMoveSelectedStrokes,
        // Снимок «грациозного отпускания» — на момент коммита, пока кэш фона валиден.
        onSelectionDragCommitted = { dx, dy ->
            releaseGrace.capture(
                backdrop = dragBackground.cachedFor(
                    allStrokes, selectedStrokeIds, viewportState, canvasSize.width, canvasSize.height
                ),
                dx = dx,
                dy = dy,
                viewport = viewportState,
                widthPx = canvasSize.width,
                heightPx = canvasSize.height,
                selectedIds = selectedStrokeIds
            )
        },
        onImageSelected = onImageSelected,
        onUpdateImageBounds = onUpdateImageBounds,
        onCropRectChanged = onCropRectChanged,
        onEraseSessionBegin = onEraseSessionBegin,
        onEraseSessionEnd = onEraseSessionEnd,
        onTransform = onTransformDebounced
    )

    // Нижняя граница масштаба: при scale → 0 ширина лассо (2.5f / scale) улетела бы в бесконечность.
    val currentScaleFloat = viewportState.scale.toFloat().coerceAtLeast(0.1f)

    // Холст собран из ДВУХ слоёв вместо одного Canvas.
    //
    // Замер (SM-X400, 60 Гц): после P0 кадр драга выделения стоил draw 7.8 + render 10.0 +
    // gpu 10.6 мс — сцена (сетка, фото, фон) перерисовывалась целиком, хотя менялось только
    // положение выделения. Статический слой лежит в собственном graphicsLayer: HWUI держит
    // его текстуру, пока обновляется только динамический слой. Сцена перерисовывается лишь
    // при смене самой сцены (вьюпорт, контент, картинки, готовность растра, старт/конец драга).
    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                canvasSize = IntSize(size.width, size.height)
                onCanvasViewportSizeChanged(size.width, size.height)
            }
            .background(backgroundColor)
            .canvasGestures(gestureHandler, renderState.pathCache)
    ) {
        StaticCanvasLayer(
            quadtree = quadtree,
            boardId = boardId,
            viewportState = viewportState,
            images = images,
            imageCache = imageCache,
            imageLoadTick = imageLoadTick,
            contentTick = contentTick,
            allStrokes = allStrokes,
            selectedStrokeIds = selectedStrokeIds,
            gridColor = gridColor,
            coordinator = coordinator,
            mode = mode,
            renderState = renderState,
            interactionState = interactionState,
            gestureHandler = gestureHandler,
            visibleBounds = visibleBounds
        )
        DynamicCanvasLayer(
            imageLoadTick = imageLoadTick,
            quadtree = quadtree,
            boardId = boardId,
            viewportState = viewportState,
            images = images,
            selectedImageId = selectedImageId,
            imageCache = imageCache,
            allStrokes = allStrokes,
            activeBrush = activeBrush,
            selectedStrokeIds = selectedStrokeIds,
            selectionBounds = selectionBounds,
            cropMode = cropMode,
            cropImageId = cropImageId,
            cropInnerRect = cropInnerRect,
            coordinator = coordinator,
            mode = mode,
            renderState = renderState,
            interactionState = interactionState,
            gestureHandler = gestureHandler,
            visibleBounds = visibleBounds,
            canvasSize = canvasSize,
            currentScaleFloat = currentScaleFloat
        )
    }
}
