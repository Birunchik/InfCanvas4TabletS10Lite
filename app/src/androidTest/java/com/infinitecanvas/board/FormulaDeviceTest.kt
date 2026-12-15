package com.infinitecanvas.board

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run writeSamples and reopenSamples as separate instrumentation invocations. */
class FormulaDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val scratch = File(app.cacheDir, "formula-device-test")
    private val isolated = object : ContextWrapper(app) {
        override fun getApplicationContext() = this
        override fun getNoBackupFilesDir() = scratch
    }
    private val label = "\\sum_{n=1}^{\\infty} \\frac{1}{n^2}"

    @Test fun writeSamples() = runBlocking {
        assumeTrue(app.packageName == "com.infinitecanvas.board.formulas")
        val store = AppContainer(isolated).formulaStore
        val stroke = Stroke.create(9, listOf(StrokePoint(-1.25, 4.0, 0.75f, 27)), Brush())
        val before = store.count()
        store.save(3, listOf(stroke), label)
        store.save(4, listOf(stroke), "")
        assertEquals(before + 2, store.count())
        File(scratch, "expected.txt").writeText(store.count().toString())
    }

    @Test fun reopenSamples() = runBlocking {
        assumeTrue(app.packageName == "com.infinitecanvas.board.formulas")
        val expected = File(scratch, "expected.txt")
        assumeTrue(expected.isFile)
        val store = AppContainer(isolated).formulaStore
        val count = expected.readText().toInt()
        assertEquals(count, store.count())
        val target = File(scratch, "export.jsonl")
        store.export(Uri.fromFile(target))
        val first = target.readText()
        target.appendText("stale")
        store.export(Uri.fromFile(target))
        assertEquals(first, target.readText())
        val rows = target.readLines().map { JSONObject(it) }
        assertEquals(count, rows.size)
        assertTrue(rows.any { it.isNull("latex") })
        assertTrue(rows.any { it.optString("latex") == label })
        val point = rows.first().getJSONArray("strokes").getJSONObject(0)
            .getJSONArray("points").getJSONObject(0)
        assertEquals(-1.25, point.getDouble("x"), 0.0)
        assertEquals(27L, point.getLong("timestampMs"))
        val failure = runCatching { store.export(Uri.fromFile(scratch)) }
        assertTrue(failure.isFailure)
        assertEquals(count, store.count())
    }
}
