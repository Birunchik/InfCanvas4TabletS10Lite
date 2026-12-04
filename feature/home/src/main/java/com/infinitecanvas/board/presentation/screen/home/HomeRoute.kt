package com.infinitecanvas.board.presentation.screen.home

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.repository.BoardRepository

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
    onOpenBoard: (Long) -> Unit
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModelFactory(repository, settingsStore, boardTransfer)
    )
    HomeScreen(
        viewModel = viewModel,
        onOpenBoard = onOpenBoard
    )
}
