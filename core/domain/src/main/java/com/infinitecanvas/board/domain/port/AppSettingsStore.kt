package com.infinitecanvas.board.domain.port

import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardGridSize
import kotlinx.coroutines.flow.Flow

/**
 * Контракт хранилища глобальных настроек. Реализация (SharedPreferences) живёт в
 * core:data; наружу отдаётся только этот интерфейс.
 */
interface AppSettingsStore {
    val settings: Flow<AppSettings>
    suspend fun setScribbleEraseEnabled(enabled: Boolean)
    suspend fun setAirSelectDeleteEnabled(enabled: Boolean)
    suspend fun setBoardGrid(grid: BoardGridSize)
}
