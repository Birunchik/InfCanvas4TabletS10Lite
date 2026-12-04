package com.infinitecanvas.board.presentation.screen.home

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.pane.BoardsGridPane
import java.io.File
import com.infinitecanvas.board.presentation.screen.home.dialog.CreateFolderDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.DeleteConfirmationDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.MoveToFolderDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.SearchDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.SettingsDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.TextInputDialog
import com.infinitecanvas.board.presentation.screen.home.sidebar.FolderSidebarContent
import kotlinx.coroutines.launch

@Composable
internal fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenBoard: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { error ->
            snackbarHostState.showSnackbar(
                message = context.getStringRes(error.messageResId)
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.infoEvents.collect { messageResId ->
            snackbarHostState.showSnackbar(
                message = context.getStringRes(messageResId)
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.shareBoardEvents.collect { file ->
            shareBoardFile(context, file)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.openBoardEvents.collect { boardId ->
            onOpenBoard(boardId)
        }
    }

    var dialogState by remember { mutableStateOf<HomeDialogState>(HomeDialogState.None) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    // Доска, для которой открыт системный диалог «Сохранить как». Хранится между
    // вызовом launch() и колбэком результата: колбэк сам по себе не знает, какую
    // доску экспортировали.
    var pendingExportBoard by remember { mutableStateOf<BoardSummary?>(null) }

    // Импорт: открывает любой файл; несовпадение формата отфильтрует BoardTransfer.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importBoard(uri)
    }

    // Экспорт: системный «Сохранить как» с предложенным именем <название>.infcanvas.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(INF_CANVAS_MIME)
    ) { uri ->
        val board = pendingExportBoard
        pendingExportBoard = null
        if (uri != null && board != null) viewModel.exportBoard(board.id, uri)
    }

    val onRequestImport: () -> Unit = {
        importLauncher.launch(arrayOf("*/*"))
    }

    val onRequestExportBoard: (BoardSummary) -> Unit = { board ->
        pendingExportBoard = board
        exportLauncher.launch("${sanitizeFileName(board.title)}.infcanvas")
    }

    val onRequestShareBoard: (BoardSummary) -> Unit = { board ->
        val file = createShareFile(context, board.title)
        viewModel.shareBoard(board.id, file)
    }

    val folderNamesById = remember(state.folders) {
        state.folders.associate { it.id to it.name }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val usePermanentDrawer = maxWidth >= 600.dp

        if (usePermanentDrawer) {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        FolderSidebarContent(
                            folders = state.folders,
                            selectedFilter = state.selectedFilter,
                            selectedFolderIds = state.selectedFolderIds,
                            selectionMode = state.selectionMode,
                            onSelectFilter = viewModel::selectFilter,
                            onToggleFolderSelection = viewModel::toggleFolderSelection,
                            onRequestCreateFolder = { dialogState = HomeDialogState.CreateFolder },
                            onRequestDeleteSelectedFolders = { dialogState = HomeDialogState.DeleteSelectedFolders },
                            onRequestRenameFolder = { dialogState = HomeDialogState.RenameFolder(it) },
                            onRequestDeleteFolder = { dialogState = HomeDialogState.DeleteFolder(it) }
                        )
                    }
                }
            ) {
                BoardsGridPane(
                    state = state,
                    folderNamesById = folderNamesById,
                    onOpenDrawer = null,
                    onRequestSearch = { showSearchDialog = true },
                    onRequestImport = onRequestImport,
                    onSelectSortOrder = viewModel::selectSortOrder,
                    onRequestSettings = { showSettingsDialog = true },
                    onCreateBoard = { dialogState = HomeDialogState.CreateBoard },
                    onOpenBoard = onOpenBoard,
                    onToggleBoardSelection = viewModel::toggleBoardSelection,
                    onClearSelection = viewModel::clearSelection,
                    onRequestRenameBoard = { dialogState = HomeDialogState.RenameBoard(it) },
                    onRequestMoveBoard = { dialogState = HomeDialogState.MoveBoard(it) },
                    onRequestShareBoard = onRequestShareBoard,
                    onRequestExportBoard = onRequestExportBoard,
                    onRequestPinBoard = { viewModel.setBoardPinned(it.id, !it.isPinned) },
                    onDeleteBoard = { dialogState = HomeDialogState.DeleteBoard(it) },
                    onMoveSelectedBoards = { dialogState = HomeDialogState.MoveSelectedBoards },
                    onPinSelectedBoards = { viewModel.pinSelectedBoards(true) },
                    onDeleteSelectedBoards = { dialogState = HomeDialogState.DeleteSelectedBoards },
                    snackbarHostState = snackbarHostState
                )
            }
        } else {
            val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
            val scope = rememberCoroutineScope()

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet {
                        FolderSidebarContent(
                            folders = state.folders,
                            selectedFilter = state.selectedFilter,
                            selectedFolderIds = state.selectedFolderIds,
                            selectionMode = state.selectionMode,
                            onSelectFilter = { filter ->
                                viewModel.selectFilter(filter)
                                scope.launch { drawerState.close() }
                            },
                            onToggleFolderSelection = viewModel::toggleFolderSelection,
                            onRequestCreateFolder = { dialogState = HomeDialogState.CreateFolder },
                            onRequestDeleteSelectedFolders = { dialogState = HomeDialogState.DeleteSelectedFolders },
                            onRequestRenameFolder = { dialogState = HomeDialogState.RenameFolder(it) },
                            onRequestDeleteFolder = { dialogState = HomeDialogState.DeleteFolder(it) }
                        )
                    }
                }
            ) {
                BoardsGridPane(
                    state = state,
                    folderNamesById = folderNamesById,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onRequestSearch = { showSearchDialog = true },
                    onRequestImport = onRequestImport,
                    onSelectSortOrder = viewModel::selectSortOrder,
                    onRequestSettings = { showSettingsDialog = true },
                    onCreateBoard = { dialogState = HomeDialogState.CreateBoard },
                    onOpenBoard = onOpenBoard,
                    onToggleBoardSelection = viewModel::toggleBoardSelection,
                    onClearSelection = viewModel::clearSelection,
                    onRequestRenameBoard = { dialogState = HomeDialogState.RenameBoard(it) },
                    onRequestMoveBoard = { dialogState = HomeDialogState.MoveBoard(it) },
                    onRequestShareBoard = onRequestShareBoard,
                    onRequestExportBoard = onRequestExportBoard,
                    onRequestPinBoard = { viewModel.setBoardPinned(it.id, !it.isPinned) },
                    onDeleteBoard = { dialogState = HomeDialogState.DeleteBoard(it) },
                    onMoveSelectedBoards = { dialogState = HomeDialogState.MoveSelectedBoards },
                    onPinSelectedBoards = { viewModel.pinSelectedBoards(true) },
                    onDeleteSelectedBoards = { dialogState = HomeDialogState.DeleteSelectedBoards },
                    snackbarHostState = snackbarHostState
                )
            }
        }
    }

    if (showSearchDialog) {
        SearchDialog(
            initialQuery = state.searchQuery,
            onDismiss = { showSearchDialog = false },
            onQueryChange = viewModel::updateSearchQuery
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            scribbleEraseEnabled = settings.scribbleEraseEnabled,
            airSelectDeleteEnabled = settings.airSelectDeleteEnabled,
            onScribbleEraseChange = viewModel::setScribbleEraseEnabled,
            onAirSelectDeleteChange = viewModel::setAirSelectDeleteEnabled,
            onDismiss = { showSettingsDialog = false }
        )
    }

    when (val dialog = dialogState) {
        HomeDialogState.None -> Unit

        HomeDialogState.CreateFolder -> CreateFolderDialog(
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = { name, colorArgb ->
                viewModel.createFolder(name, colorArgb)
                dialogState = HomeDialogState.None
            }
        )

        HomeDialogState.CreateBoard -> TextInputDialog(
            title = stringResource(R.string.dialog_new_board_title),
            confirmLabel = stringResource(R.string.action_create),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = { name ->
                viewModel.createAndOpenBoard(name.trim())
                dialogState = HomeDialogState.None
            }
        )

        is HomeDialogState.RenameFolder -> TextInputDialog(
            title = stringResource(R.string.dialog_rename_folder_title),
            initialValue = dialog.folder.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = { newName ->
                viewModel.renameFolder(dialog.folder.id, newName)
                dialogState = HomeDialogState.None
            }
        )

        is HomeDialogState.RenameBoard -> TextInputDialog(
            title = stringResource(R.string.dialog_rename_board_title),
            initialValue = dialog.board.title,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = { newTitle ->
                viewModel.renameBoard(dialog.board.id, newTitle)
                dialogState = HomeDialogState.None
            }
        )

        is HomeDialogState.MoveBoard -> MoveToFolderDialog(
            folders = state.folders,
            currentFolderId = dialog.board.folderId,
            onDismiss = { dialogState = HomeDialogState.None },
            onSelectFolder = { targetFolderId ->
                viewModel.moveBoardToFolder(dialog.board.id, targetFolderId)
                dialogState = HomeDialogState.None
            }
        )

        is HomeDialogState.DeleteBoard -> DeleteConfirmationDialog(
            title = stringResource(R.string.dialog_delete_board_title),
            message = stringResource(R.string.dialog_delete_board_message, dialog.board.title),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = {
                viewModel.deleteBoard(dialog.board.id)
                dialogState = HomeDialogState.None
            }
        )

        is HomeDialogState.DeleteFolder -> DeleteConfirmationDialog(
            title = stringResource(R.string.dialog_delete_folder_title),
            message = stringResource(
                R.string.dialog_delete_folder_message,
                dialog.folder.name,
                stringResource(R.string.folder_unassigned)
            ),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = {
                viewModel.deleteFolder(dialog.folder.id)
                dialogState = HomeDialogState.None
            }
        )

        HomeDialogState.DeleteSelectedBoards -> DeleteConfirmationDialog(
            title = stringResource(R.string.action_delete_selected),
            message = stringResource(R.string.dialog_delete_selected_boards_message),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = {
                viewModel.deleteSelectedBoards()
                dialogState = HomeDialogState.None
            }
        )

        HomeDialogState.MoveSelectedBoards -> MoveToFolderDialog(
            folders = state.folders,
            // Для набора досок нет единой текущей папки — начинаем выбор с нуля.
            currentFolderId = null,
            onDismiss = { dialogState = HomeDialogState.None },
            onSelectFolder = { targetFolderId ->
                viewModel.moveSelectedBoardsToFolder(targetFolderId)
                dialogState = HomeDialogState.None
            }
        )

        HomeDialogState.DeleteSelectedFolders -> DeleteConfirmationDialog(
            title = stringResource(R.string.action_delete_selected),
            message = stringResource(R.string.dialog_delete_selected_folders_message),
            onDismiss = { dialogState = HomeDialogState.None },
            onConfirm = {
                viewModel.deleteSelectedFolders()
                dialogState = HomeDialogState.None
            }
        )
    }
}
/**
 * Обёртка над Context.getString для вызова из LaunchedEffect: messageResId
 * известен только в runtime (Flow-событие), поэтому stringResource не подходит —
 * это @Composable-функция, её нельзя вызывать из suspend-контекста.
 */
@SuppressLint("LocalContextGetResourceValueCall")
private fun Context.getStringRes(@StringRes resId: Int): String = getString(resId)

/** MIME-тип контейнера доски (совпадает с расширением .infcanvas). */
private const val INF_CANVAS_MIME = "application/x-infcanvas"

/** Каталог в cacheDir для файлов, отдаваемых через FileProvider («Поделиться»). */
private const val SHARED_BOARDS_DIR = "shared_boards"

/** Превращает название доски в безопасное имя файла для «Сохранить как». */
private fun sanitizeFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    return cleaned.ifBlank { "board" }
}

/** Создаёт уникальный .infcanvas-файл в cacheDir/shared_boards/ для «Поделиться». */
private fun createShareFile(context: Context, title: String): File {
    val dir = File(context.cacheDir, SHARED_BOARDS_DIR).apply { mkdirs() }
    return File(dir, "${sanitizeFileName(title)}_${System.currentTimeMillis()}.infcanvas")
}

/** Открывает системный share-sheet для готового .infcanvas-файла доски. */
private fun shareBoardFile(context: Context, file: File) {
    val authority = "${context.packageName}.fileprovider"
    val uri = FileProvider.getUriForFile(context, authority, file)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = INF_CANVAS_MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(
        sendIntent,
        context.getString(R.string.share_board_chooser_title)
    )
    context.startActivity(chooser)
}