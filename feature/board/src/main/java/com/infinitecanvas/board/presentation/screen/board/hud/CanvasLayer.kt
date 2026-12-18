package com.infinitecanvas.board.presentation.screen.board.hud

import com.infinitecanvas.board.presentation.screen.board.traceBoardComposition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import com.infinitecanvas.board.domain.model.ViewportState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import com.infinitecanvas.feature.board.R
import androidx.compose.ui.graphics.Path
import com.infinitecanvas.board.domain.spatial.ScribbleGesture
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.presentation.canvas.BoardImageCache
import com.infinitecanvas.board.presentation.canvas.InfiniteCanvasView
import com.infinitecanvas.board.presentation.screen.board.BoardViewModel
import com.infinitecanvas.feature.board.BuildConfig
import kotlinx.coroutines.delay

@Composable
internal fun CanvasLayer(
    viewport: State<ViewportState>,
    boardId: Long,
    viewModel: BoardViewModel,
    imageStore: ImageStore,
    isZoomLocked: Boolean
) {
    traceBoardComposition("IC_uiCanvas")
    val images by viewModel.images.collectAsState()
    val selectedImageId by viewModel.selectedImageId.collectAsState()
    val activeTool by viewModel.activeTool.collectAsState()
    val lassoMode by viewModel.lassoMode.collectAsState()
    val context = LocalContext.current
    val activeBrush by viewModel.activeBrush.collectAsState()
    val selectedStrokeIds by viewModel.selectedStrokeIds.collectAsState()

    // Полный список штрихов — вход для растрового LOD-слоя (при отдалении доска
    // рисуется одним битмапом вместо тысяч векторных штрихов).
    val strokes by viewModel.strokes.collectAsState()

    // Добавляем подписки для новых параметров
    val selectionContour by viewModel.selectionContour.collectAsState()
    val selectionBounds by viewModel.selectionBounds.collectAsState()
    val quadtree by viewModel.quadtree.collectAsState()
    val cropMode by viewModel.cropMode.collectAsState()
    val cropImageId by viewModel.cropImageId.collectAsState()
    val cropInnerRect by viewModel.cropInnerRect.collectAsState()
    val airSelectDeleteEnabled by viewModel.airSelectDeleteEnabled.collectAsState()
    val contentTick by viewModel.contentTick.collectAsState()

    // Bitmap — тяжёлый и не immutable объект, его нельзя класть в StateFlow, поэтому
    // кэш лишь инкрементит тик: Canvas перерисуется, когда картинка догрузится.
    var imageLoadTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // Ключ — imageStore: кэш не должен переживать смену хранилища, иначе
    // отдавал бы bitmap удалённых или подменённых файлов.
    val imageCache = remember(imageStore) {
        BoardImageCache(
            imageStore = imageStore,
            scope = scope,
            onImageLoaded = { imageLoadTick++ }
        )
    }

    var preview by remember(boardId) { mutableStateOf<ScribbleGesture?>(null) }
    WithViewport(viewport) { viewportState ->
        InfiniteCanvasView(
            boardId = boardId,
            isZoomLocked = isZoomLocked,
            viewportState = viewportState,
            images = images,
            selectedImageId = selectedImageId,
            imageCache = imageCache,
            imageLoadTick = imageLoadTick,
            activeTool = activeTool,
            lassoMode = lassoMode,
            onScreenshot = {
                if (it == null) Toast.makeText(context, R.string.screenshot_error, Toast.LENGTH_SHORT).show()
                else scope.launch { shareScreenshot(context, it) }
            },
            activeBrush = activeBrush,
            selectedStrokeIds = selectedStrokeIds,
            selectionBounds = selectionBounds,
            selectionContour = selectionContour,
            quadtree = quadtree,
            contentTick = contentTick,
            allStrokes = strokes,
            cropMode = cropMode,
            cropImageId = cropImageId,
            cropInnerRect = cropInnerRect,
            airSelectDeleteEnabled = airSelectDeleteEnabled,
            // Палец не рисует: одиночный touch уходит в pan/zoom (если не попал в картинку),
            // иначе ладонь оставляла бы штрихи при работе пером.
            allowFingerDrawing = false,
            onCanvasViewportSizeChanged = viewModel::updateCanvasViewportSize,
            nextStrokeId = viewModel::nextStrokeId,
            onStrokeCommitted = { stroke ->
                val gesture = viewModel.onStrokeCommitted(stroke)
                if (BuildConfig.DEBUG) preview = gesture
            },
            onEraseStrokes = viewModel::eraseStrokesByIds,
            onStrokesSelected = viewModel::selectStrokes,
            onLassoSelectionCommitted = viewModel::commitLassoSelection,
            onMoveSelectedStrokes = viewModel::moveSelectedStrokes,
            onImageSelected = viewModel::selectImage,
            onUpdateImageBounds = viewModel::updateImageBounds,
            onCropRectChanged = viewModel::updateCropRect,
            onEraseSessionBegin = viewModel::beginEraseSession,
            onEraseSessionEnd = viewModel::endEraseSession,
            onTransform = viewModel::onTransform
        )
    }

    // В отладочной сборке кратко показываем ту же маску, по которой выбирались штрихи.
    if (BuildConfig.DEBUG) preview?.let { mask ->
        LaunchedEffect(mask) {
            delay(650)
            preview = null
        }
        val viewportState = viewport.value
        val outline = remember(mask, viewportState) {
            val path = Path()
            with(viewportState) {
                mask.forEachStrip { ax, ay, bx, by, cx, cy, dx, dy ->
                    path.moveTo(worldToScreenX(ax), worldToScreenY(ay))
                    path.lineTo(worldToScreenX(bx), worldToScreenY(by))
                    path.lineTo(worldToScreenX(cx), worldToScreenY(cy))
                    path.lineTo(worldToScreenX(dx), worldToScreenY(dy))
                    path.close()
                }
            }
            path
        }
        Canvas(Modifier.fillMaxSize()) { drawPath(outline, Color(0x40EF3333)) }
    }
}

// Keep camera updates out of the scope that installs the board subscriptions.
@Composable
private fun WithViewport(
    viewport: State<ViewportState>,
    content: @Composable (ViewportState) -> Unit
) {
    traceBoardComposition("IC_uiViewport")
    content(viewport.value)
}
