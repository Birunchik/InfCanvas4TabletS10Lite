package com.infinitecanvas.board.presentation.screen.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ShareFileTest {
    private val cache = File("cache")

    @Test
    fun repeatedSharesUseSeparateDirectoriesAndKeepTheTitle() {
        val first = File(createShareDirectory(cache), boardFileName("Математика 2026"))
        val second = File(createShareDirectory(cache), boardFileName("Математика 2026"))

        assertEquals("Математика 2026.infcanvas", first.name)
        assertEquals(first.name, second.name)
        assertNotEquals(first.parentFile, second.parentFile)
        assertEquals(File(cache, "shared_boards"), first.parentFile?.parentFile)
    }

    @Test
    fun unsafeAndEmptyTitlesStillProduceValidNames() {
        assertEquals("А_Б.infcanvas", boardFileName(" А/Б "))
        assertEquals("board.infcanvas", boardFileName("  "))
    }
}
