package com.infinitecanvas.board.presentation.screen.home

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.repository.BoardRepository

internal val LocalPreviewModifier = staticCompositionLocalOf<@Composable (Long) -> Modifier> {
    { Modifier }
}

/**
 * Публичный вход в экран списка досок.
 *
 * `:app` передаёт репозиторий, порт переноса и колбэк навигации; ViewModel/фабрика — деталь модуля.
 */
@Composable
fun HomeRoute(
    repository: BoardRepository,
    settingsStore: AppSettingsStore,
    boardTransfer: BoardTransfer,
    initialImportUri: Uri? = null,
    onInitialImportHandled: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenBoard: (Long) -> Unit,
    previewModifier: @Composable (Long) -> Modifier = { Modifier }
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModelFactory(repository, settingsStore, boardTransfer)
    )
    CompositionLocalProvider(LocalPreviewModifier provides previewModifier) {
        HomeScreen(
            viewModel = viewModel,
            initialImportUri = initialImportUri,
            onInitialImportHandled = onInitialImportHandled,
            onOpenSettings = onOpenSettings,
            onOpenBoard = onOpenBoard
        )
    }
}
