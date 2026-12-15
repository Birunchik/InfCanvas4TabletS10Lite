package com.infinitecanvas.board.testing

import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.port.AppSettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Управляемый фейк глобальных настроек: значения меняются синхронно и наблюдаются
 * через [settings].
 */
class FakeAppSettingsStore(
    initial: AppSettings = AppSettings()
) : AppSettingsStore {

    private val _settings = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = _settings.asStateFlow()

    override suspend fun setBoardGrid(grid: BoardGridSize) {
        _settings.update { it.copy(boardGrid = grid) }
    }

    override suspend fun setScribbleEraseEnabled(enabled: Boolean) {
        _settings.update { it.copy(scribbleEraseEnabled = enabled) }
    }

    override suspend fun setAirSelectDeleteEnabled(enabled: Boolean) {
        _settings.update { it.copy(airSelectDeleteEnabled = enabled) }
    }
}
