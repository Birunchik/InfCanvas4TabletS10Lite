package com.infinitecanvas.board.presentation.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinitecanvas.board.domain.port.AppSettingsStore
import kotlinx.coroutines.launch

internal class SettingsViewModel(private val store: AppSettingsStore) : ViewModel() {
    val settings = store.settings

    fun setScribbleEraseEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setScribbleEraseEnabled(enabled) }
    }

    fun setAirSelectDeleteEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setAirSelectDeleteEnabled(enabled) }
    }
}
