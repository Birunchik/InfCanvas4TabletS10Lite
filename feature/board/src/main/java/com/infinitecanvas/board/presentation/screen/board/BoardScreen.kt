package com.infinitecanvas.board.presentation.screen.board

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.presentation.screen.board.hud.BoardBottomHud
import com.infinitecanvas.board.presentation.screen.board.hud.BoardHeaderBar
import com.infinitecanvas.board.presentation.screen.board.hud.BoardTopBar
import com.infinitecanvas.board.presentation.screen.board.hud.CanvasLayer
import kotlin.math.roundToInt

// Экран — «склейка» ViewModel и HUD: собственного состояния не хранит, поэтому
// поворот экрана не сбрасывает инструмент и выделение.
@Composable
internal fun BoardScreen(
    boardId: Long,
    viewModel: BoardViewModel,
    formulas: FormulaCollection,
    imageStore: ImageStore,
    onNavigateBack: () -> Unit
) {
    // Ключ boardId: переход на другую доску без пересоздания экрана должен вызвать
    // openBoard заново (повторный вход в ту же доску ViewModel проигнорирует).
    LaunchedEffect(boardId) {
        viewModel.openBoard(boardId)
    }

    // Внутри доски скрываем системные панели (статус-бар со временем/Wi-Fi/батареей
    // и навигационную панель «выхода»), по свайпу они временно показываются (8).
    val view = LocalView.current
    DisposableEffect(view) {
        val activity = view.context.findActivity()
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // flush асинхронен: back (системный или кнопка) навигирует только после записи.
    val handleExit: () -> Unit = {
        viewModel.flushSaveAndThumbnail {
            onNavigateBack()
        }
    }

    BackHandler(onBack = handleExit)

    traceBoardComposition("IC_uiScreen")
    val activeTool by viewModel.activeTool.collectAsState()
    val lassoMode by viewModel.lassoMode.collectAsState()
    val addToSelection by viewModel.addToSelection.collectAsState()
    val activeBrush by viewModel.activeBrush.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val presetColors by viewModel.presetColors.collectAsState()
    val selectedPresetIndex by viewModel.selectedPresetIndex.collectAsState()
    val isZoomLocked by viewModel.isZoomLocked.collectAsState()
    val selectedStrokeIds by viewModel.selectedStrokeIds.collectAsState()
    val hasClipboardContent by viewModel.hasClipboardContent.collectAsState()
    val isSelectedImagePinned by viewModel.isSelectedImagePinned.collectAsState()
    // Pass the state through without subscribing the whole screen to camera motion.
    val viewport = viewModel.viewportState.collectAsState()
    val hasSelectedImage by viewModel.hasSelectedImage.collectAsState()
    val cropMode by viewModel.cropMode.collectAsState()
    val boardTitle by viewModel.boardTitle.collectAsState()

    FormulaDialog(formulas)
    Box(modifier = Modifier.fillMaxSize()) {
        CanvasLayer(
            viewport = viewport,
            boardId = boardId,
            viewModel = viewModel,
            imageStore = imageStore,
            isZoomLocked = isZoomLocked
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Верхняя панель: название доски + домой (слева) + картинки (справа).
            BoardHeaderBar(
                title = boardTitle,
                onFormulas = { formulas.open(boardId, viewModel.strokes.value, selectedStrokeIds) },
                createTempCameraFile = viewModel::createTempCameraFile,
                onImageUriReady = { uri -> viewModel.insertImageFromUri(boardId, uri) },
                onNavigateBack = handleExit,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
            )

            // Панель инструментов — вплотную под шапкой, на всю ширину экрана,
            // поэтому здесь, в Column, а не поверх холста.
            BoardTopBar(
                selectedPresetIndex = selectedPresetIndex,
                activeTool = activeTool,
                activeBrush = activeBrush,
                canUndo = canUndo,
                canRedo = canRedo,
                presetColors = presetColors,
                modifier = Modifier.fillMaxWidth(),
                onSelectBrushType = { viewModel.selectBrushType(it) },
                onSelectEraser = { viewModel.selectEraser() },
                onSelectLasso = viewModel::selectLassoTool,
                lassoMode = lassoMode,
                addToSelection = addToSelection,
                onModeChange = viewModel::setLassoMode,
                onAddChange = viewModel::setAddToSelection,
                onUndo = { viewModel.undo() },
                onRedo = { viewModel.redo() },
                onSetBrushSize = { viewModel.setSnappedBrushSize(it, step = 4f) },
                onSelectColor = { viewModel.selectColor(it) },
                onSelectPresetIndex = { viewModel.selectPresetIndex(it) },
                onRemovePresetColor = { viewModel.removePresetColor(it) },
                onUpdatePresetColor = { index, color -> viewModel.updatePresetColorAt(index, color) },
                onPinColor = { viewModel.pinCurrentColor(it) }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // Верх холста (fillMaxSize) перекрыт шапкой и тулбаром: сообщаем
                    // ViewModel высоту перекрытия, чтобы минимальный зум вписывал
                    // доску именно в видимую область. Координата берётся в Column,
                    // у которой начало совпадает с началом холста.
                    .onGloballyPositioned { coordinates ->
                        viewModel.updateCanvasVisibleTop(
                            coordinates.positionInParent().y.roundToInt()
                        )
                    }
            ) {
                BoardBottomHud(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(16.dp),
                    viewport = viewport,
                    isZoomLocked = isZoomLocked,
                    selectedCount = selectedStrokeIds.size,
                    hasClipboardContent = hasClipboardContent,
                    isSelectedImagePinned = isSelectedImagePinned,
                    hasSelectedImage = hasSelectedImage,
                    cropMode = cropMode,
                    onTogglePinSelectedImage = { viewModel.togglePinSelectedImage() },
                    onToggleZoomLock = { viewModel.toggleZoomLock() },
                    onResetZoom = viewModel::fitViewport,
                    onCopySelected = { viewModel.copySelectedStrokes() },
                    onPasteClipboard = { viewModel.pasteClipboardStrokes() },
                    onDeleteSelected = { viewModel.deleteSelectedStrokes() },
                    onDeleteSelectedImage = { viewModel.deleteSelectedImage() },
                    onEnterCropMode = { viewModel.enterCropMode() },
                    onApplyCrop = { viewModel.exitCropMode(apply = true) },
                    onCancelCrop = { viewModel.exitCropMode(apply = false) }
                )
            }
        }
    }
}

// Разворачивает ContextWrapper до Activity (в Compose LocalView.current.context может
// быть обёрткой), чтобы получить Window для управления системными панелями.
private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

// Keep this in the caller's restart scope. Record only successful compositions.
@Composable
@androidx.compose.runtime.NonRestartableComposable
internal fun traceBoardComposition(name: String) {
    if (android.os.Trace.isEnabled()) {
        androidx.compose.runtime.SideEffect { android.os.Trace.setCounter(name, System.nanoTime()) }
    }
}
