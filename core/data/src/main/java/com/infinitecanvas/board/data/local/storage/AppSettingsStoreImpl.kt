package com.infinitecanvas.board.data.local.storage

import android.content.Context
import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.port.AppSettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Реализация глобальных настроек на SharedPreferences. internal: наружу отдаётся
 * только доменный [AppSettingsStore] через [createAppSettingsStore].
 */
internal class AppSettingsStoreImpl(context: Context) : AppSettingsStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    override val settings: Flow<AppSettings> = _settings.asStateFlow()

    override suspend fun setScribbleEraseEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCRIBBLE_ERASE, enabled).apply()
        _settings.update { it.copy(scribbleEraseEnabled = enabled) }
    }

    override suspend fun setAirSelectDeleteEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AIR_SELECT_DELETE, enabled).apply()
        _settings.update { it.copy(airSelectDeleteEnabled = enabled) }
    }

    override suspend fun setBoardGrid(grid: BoardGridSize) {
        prefs.edit().putInt(KEY_BOARD_COLUMNS, grid.columns).apply()
        _settings.update { it.copy(boardGrid = grid) }
    }

    private fun load(): AppSettings = AppSettings(
        boardGrid = BoardGridSize.fromColumns(prefs.getInt(KEY_BOARD_COLUMNS, 0)),
        scribbleEraseEnabled = prefs.getBoolean(KEY_SCRIBBLE_ERASE, true),
        airSelectDeleteEnabled = prefs.getBoolean(KEY_AIR_SELECT_DELETE, true)
    )

    private companion object {
        const val PREFS_NAME = "infcanvas_settings"
        const val KEY_BOARD_COLUMNS = "board_grid_columns"
        const val KEY_SCRIBBLE_ERASE = "scribble_erase_enabled"
        const val KEY_AIR_SELECT_DELETE = "air_select_delete_enabled"
    }
}

/** Фабрика для composition root (`:app`): скрывает SharedPreferences-реализацию. */
fun createAppSettingsStore(context: Context): AppSettingsStore =
    AppSettingsStoreImpl(context)
