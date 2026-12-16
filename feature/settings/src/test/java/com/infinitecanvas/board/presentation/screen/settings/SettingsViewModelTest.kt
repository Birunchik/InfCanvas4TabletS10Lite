package com.infinitecanvas.board.presentation.screen.settings

import com.infinitecanvas.board.domain.model.AppSettings
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.testing.FakeAppSettingsStore
import com.infinitecanvas.board.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test
    fun switchesUpdateIndependentlyAndPreserveGrid() = runTest {
        val initial = AppSettings(scribbleEraseEnabled = false, boardGrid = BoardGridSize.FOUR)
        val store = FakeAppSettingsStore(initial)
        val vm = SettingsViewModel(store)
        assertEquals(initial, vm.settings.first())

        vm.setAirSelectDeleteEnabled(false)
        val bothOff = initial.copy(airSelectDeleteEnabled = false)
        assertEquals(bothOff, store.settings.first())

        vm.setScribbleEraseEnabled(true)
        assertEquals(bothOff.copy(scribbleEraseEnabled = true), store.settings.first())
        assertEquals(store.settings.first(), vm.settings.first())
    }
}
