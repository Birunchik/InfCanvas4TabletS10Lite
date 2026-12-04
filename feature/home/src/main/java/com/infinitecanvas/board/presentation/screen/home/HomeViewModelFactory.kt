package com.infinitecanvas.board.presentation.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.repository.BoardRepository

internal class HomeViewModelFactory(
    private val repository: BoardRepository,
    private val settingsStore: AppSettingsStore,
    private val boardTransfer: BoardTransfer
) : ViewModelProvider.Factory {
    // Фабрика нужна из-за конструктора с репозиторием: без неё viewModel() не создаст HomeViewModel рефлексией
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HomeViewModel::class.java)) {
            return HomeViewModel(repository, settingsStore, boardTransfer) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
