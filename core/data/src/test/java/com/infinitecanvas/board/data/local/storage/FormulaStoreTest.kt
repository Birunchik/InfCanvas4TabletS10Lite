package com.infinitecanvas.board.data.local.storage

import com.google.common.truth.Truth.assertThat
import com.infinitecanvas.board.data.testing.testStroke
import com.infinitecanvas.board.domain.model.StrokePoint
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class FormulaStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun exportPreservesSamplesAcrossRestart() = runTest {
        val store = FormulaFiles(folder.root)
        val latex = "\\sum_{n=1}^∞\n\"ряд\""
        val ink = listOf(testStroke(9, listOf(StrokePoint(-1.25, 3.5, 0.75f, 42))), testStroke(2))
        store.save(13, ink, latex)
        store.save(14, ink, "  ")
        folder.newFile("partial.tmp")
        val reopened = FormulaFiles(folder.root)
        assertThat(reopened.count()).isEqualTo(2)
        val output = ByteArrayOutputStream()
        reopened.writeTo(output)
        val rows = output.toString("UTF-8").trimEnd().lines().map { JSONObject(it) }
        assertThat(rows).hasSize(2)
        val sample = rows.single { it.getLong("boardId") == 13L }
        assertThat(sample.getString("latex")).isEqualTo(latex)
        assertThat(rows.single { it !== sample }.isNull("latex")).isTrue()
        val strokes = sample.getJSONArray("strokes")
        assertThat(strokes.getJSONObject(1).getLong("id")).isEqualTo(2)
        val point = strokes.getJSONObject(0).getJSONArray("points").getJSONObject(0)
        assertThat(point.getDouble("x")).isEqualTo(-1.25)
        assertThat(point.getDouble("y")).isEqualTo(3.5)
        assertThat(point.getDouble("pressure")).isEqualTo(0.75)
        assertThat(point.getLong("timestampMs")).isEqualTo(42)
        assertThat(reopened.count()).isEqualTo(2)
    }
}
