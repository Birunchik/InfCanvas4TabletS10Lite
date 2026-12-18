package com.infinitecanvas.board.presentation.screen.home

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.dialog.CreateFolderDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.DeleteConfirmationDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.MoveToFolderDialog
import com.infinitecanvas.board.presentation.screen.home.dialog.TextInputDialog
import com.infinitecanvas.board.presentation.screen.home.pane.BoardActions
import com.infinitecanvas.board.presentation.screen.home.pane.BoardsGridPane
import com.infinitecanvas.board.presentation.screen.home.pane.SelectionBar
import com.infinitecanvas.board.presentation.screen.home.sidebar.FolderSidebarContent
import com.infinitecanvas.board.presentation.theme.ui.LibraryTheme
import com.infinitecanvas.feature.home.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun HomeScreen(
    viewModel: HomeViewModel,
    initialImportUri: Uri? = null,
    onInitialImportHandled: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenBoard: (Long) -> Unit
) {
    LibraryTheme { LibraryContent(viewModel, initialImportUri, onInitialImportHandled, onOpenSettings, onOpenBoard) }
}

@Composable
private fun LibraryContent(
    viewModel: HomeViewModel,
    initialImportUri: Uri?,
    onInitialImportHandled: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBoard: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val search = rememberTextFieldState(viewModel.searchQuery)
    LaunchedEffect(viewModel, search) {
        snapshotFlow { search.text.toString() }.collect(viewModel::updateSearchQuery)
    }
    val transferring by viewModel.transferInProgress.collectAsState()
    val boardGrid by viewModel.boardGrid.collectAsState()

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
        viewModel.shareBoardEvents.collect { files ->
            shareBoardFiles(context, files)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.exportReports.collect { report ->
            snackbarHostState.showSnackbar(
                context.getStringRes(R.string.export_boards_result, report.saved, report.total)
            )
        }
    }

    val settledIds = remember(viewModel) { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(viewModel) {
        viewModel.openBoardEvents.collectLatest { event ->
            val query = state.searchQuery.trim()
            if (event.createdTitle?.contains(query, ignoreCase = true) == true && state.boards.isNotEmpty()) {
                // Room может сообщить о создании до или после события открытия.
                // Не блокируем навигацию, если пользователь успел сменить папку.
                val filter = state.selectedFilter
                withTimeoutOrNull(1200L) {
                    snapshotFlow {
                        event.id in settledIds.value || state.selectedFilter != filter || state.searchQuery.trim() != query
                    }.first { it }
                }
            }
            onOpenBoard(event.id)
        }
    }

    // Доску открыли извне (ACTION_VIEW по .infcanvas из файлового менеджера): импортируем
    // её как новую и открываем — тот же путь, что и импорт через кнопку на Home.
    // Эффект идёт после подписки на openBoardEvents выше, чтобы не потерять событие открытия.
    LaunchedEffect(viewModel, initialImportUri) {
        if (initialImportUri != null) {
            viewModel.importBoard(initialImportUri)
            onInitialImportHandled()
        }
    }

    var dialogState by remember { mutableStateOf<HomeDialogState>(HomeDialogState.None) }

    // Доска, для которой открыт системный диалог «Сохранить как». Хранится между
    // вызовом launch() и колбэком результата: колбэк сам по себе не знает, какую
    // доску экспортировали.
    var pendingExportBoard by remember { mutableStateOf<BoardSummary?>(null) }
    var pendingIds by rememberSaveable { mutableStateOf(longArrayOf()) }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        val ids = pendingIds.toSet()
        pendingIds = longArrayOf()
        if (tree != null) {
            viewModel.exportBoards(ids, exportFolder(context.applicationContext.contentResolver, tree))
        }
    }
    val exportSelected: () -> Unit = {
        pendingIds = state.selectedBoardIds.toLongArray()
        folderLauncher.launch(null)
    }
    val shareSelected: () -> Unit = {
        viewModel.shareBoards(state.selectedBoardIds, context.cacheDir)
    }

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
        exportLauncher.launch(boardFileName(board.title))
    }

    val onRequestShareBoard: (BoardSummary) -> Unit = { board ->
        viewModel.shareBoards(setOf(board.id), context.cacheDir)
    }

    val boardSelectionBar: (@Composable () -> Unit)? = if (state.selectedBoardIds.isEmpty()) null else {
        {
            SelectionBar(
                count = state.selectedBoardIds.size,
                onClear = viewModel::clearSelection,
                onDelete = { dialogState = HomeDialogState.DeleteSelectedBoards },
                boards = BoardActions(
                    share = shareSelected,
                    export = exportSelected,
                    move = { dialogState = HomeDialogState.MoveSelectedBoards },
                    pin = if (state.canPin) ({ viewModel.pinSelectedBoards(true) }) else null,
                    unpin = if (state.canUnpin) ({ viewModel.pinSelectedBoards(false) }) else null,
                    transferring = transferring
                )
            )
        }
    }

    val folderNamesById = remember(state.folders) {
        state.folders.associate { it.id to it.name }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val usePermanentDrawer = maxWidth >= 600.dp
        val sidebarWidth = (maxWidth * 0.20f).coerceIn(224.dp, 280.dp)

        if (usePermanentDrawer) {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(
                        modifier = Modifier.width(sidebarWidth),
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        FolderSidebarContent(
                            folders = state.folders,
                            selectedFilter = state.selectedFilter,
                            selectedFolderIds = state.selectedFolderIds,
                            onSelectFilter = viewModel::selectFilter,
                            onToggleFolderSelection = viewModel::toggleFolderSelection,
                            onClearSelection = viewModel::clearSelection,
                            onRequestSettings = onOpenSettings,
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
                    onGridSettled = { settledIds.value = it },
                    folderNamesById = folderNamesById,
                    onOpenDrawer = null,
                    search = search,
                    onRequestImport = onRequestImport,
                    onSelectSortOrder = viewModel::selectSortOrder,
                    boardGrid = boardGrid,
                    onSelectGrid = viewModel::selectBoardGrid,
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
                    selectionBar = boardSelectionBar,
                    snackbarHostState = snackbarHostState
                )
            }
        } else {
            val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
            val scope = rememberCoroutineScope()

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        FolderSidebarContent(
                            folders = state.folders,
                            selectedFilter = state.selectedFilter,
                            selectedFolderIds = state.selectedFolderIds,
                            onSelectFilter = { filter ->
                                viewModel.selectFilter(filter)
                                scope.launch { drawerState.close() }
                            },
                            onToggleFolderSelection = viewModel::toggleFolderSelection,
                            onClearSelection = viewModel::clearSelection,
                            onRequestSettings = onOpenSettings,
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
                    onGridSettled = { settledIds.value = it },
                    folderNamesById = folderNamesById,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    search = search,
                    onRequestImport = onRequestImport,
                    onSelectSortOrder = viewModel::selectSortOrder,
                    boardGrid = boardGrid,
                    onSelectGrid = viewModel::selectBoardGrid,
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
                    selectionBar = if (state.selectedFolderIds.isNotEmpty() && drawerState.isClosed) {
                        {
                            SelectionBar(
                                count = state.selectedFolderIds.size,
                                onClear = viewModel::clearSelection,
                                onDelete = { dialogState = HomeDialogState.DeleteSelectedFolders }
                            )
                        }
                    } else boardSelectionBar,
                    snackbarHostState = snackbarHostState
                )
            }
        }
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
            isFolder = true,
            folderColor = dialog.folder.colorArgb,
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
            multiple = true,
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
private fun Context.getStringRes(@StringRes resId: Int, vararg formatArgs: Any): String =
    getString(resId, *formatArgs)

/** MIME-тип контейнера доски (совпадает с расширением .infcanvas). */
internal const val INF_CANVAS_MIME = "application/x-infcanvas"

/** Каталог в cacheDir для файлов, отдаваемых через FileProvider («Поделиться»). */
private const val SHARED_BOARDS_DIR = "shared_boards"

/** Общее имя файла для «Сохранить как» и «Поделиться». */
internal fun boardFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    return cleaned.ifBlank { "board" } + ".infcanvas"
}

/** Каждая отправка получает отдельный каталог, даже если время отправки совпало. */
internal fun createShareDirectory(cacheDir: File): File {
    val dir = File(cacheDir, SHARED_BOARDS_DIR)
    return File(dir, "${System.currentTimeMillis()}_${UUID.randomUUID()}")
}

internal fun boardShareIntent(uris: List<Uri>): Intent {
    require(uris.isNotEmpty())
    return Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = INF_CANVAS_MIME
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        clipData = ClipData.newRawUri(null, uris.first()).apply {
            for (i in 1 until uris.size) addItem(ClipData.Item(uris[i]))
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

private fun shareBoardFiles(context: Context, files: List<File>) {
    val authority = "${context.packageName}.fileprovider"
    val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
    val chooser = Intent.createChooser(
        boardShareIntent(uris),
        context.getString(if (files.size == 1) R.string.share_board_chooser_title else R.string.share_boards_title)
    )
    context.startActivity(chooser)
}
