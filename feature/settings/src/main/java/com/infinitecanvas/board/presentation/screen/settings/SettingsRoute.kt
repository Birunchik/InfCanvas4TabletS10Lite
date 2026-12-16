package com.infinitecanvas.board.presentation.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.presentation.theme.ui.LibraryTheme

@Composable
fun SettingsRoute(settingsStore: AppSettingsStore, onNavigateBack: () -> Unit) {
    val vm = viewModel { SettingsViewModel(settingsStore) }
    val settings by vm.settings.collectAsState(initial = null)
    LibraryTheme {
        SettingsScreen(
            settings = settings,
            onScribbleEraseChange = vm::setScribbleEraseEnabled,
            onAirSelectDeleteChange = vm::setAirSelectDeleteEnabled,
            onNavigateBack = onNavigateBack
        )
    }
}
