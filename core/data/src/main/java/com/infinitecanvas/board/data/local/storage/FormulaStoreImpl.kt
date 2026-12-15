package com.infinitecanvas.board.data.local.storage

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.port.FormulaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun createFormulaStore(context: Context): FormulaStore {
    val app = context.applicationContext
    val files = FormulaFiles(File(app.noBackupFilesDir, "formulas"))
    return object : FormulaStore {
        override suspend fun count() = withContext(Dispatchers.IO) { files.count() }

        override suspend fun save(boardId: Long, strokes: List<Stroke>, latex: String) =
            withContext(Dispatchers.IO) { files.save(boardId, strokes, latex) }

        override suspend fun export(destination: Uri) = withContext(Dispatchers.IO) {
            val stream = app.contentResolver.openOutputStream(destination, "wt")
                ?: throw IOException("Cannot open destination")
            stream.buffered().use { files.writeTo(it) }
        }
    }
}

internal class FormulaFiles(private val directory: File) {
    private fun ensureDirectory() {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create formula directory")
        }
    }

    private fun samples(): Array<File> {
        ensureDirectory()
        return directory.listFiles { _, name -> name.endsWith(".json") }
            ?: throw IOException("Cannot list samples")
    }

    fun count() = samples().size

    fun save(boardId: Long, strokes: List<Stroke>, latex: String) {
        require(strokes.isNotEmpty() && strokes.all { it.points.isNotEmpty() })
        ensureDirectory()
        val id = UUID.randomUUID().toString()
        val temp = File(directory, "$id.tmp")
        try {
            JsonWriter(temp.bufferedWriter()).use { out ->
                out.beginObject()
                out.name("version").value(1L)
                out.name("sampleId").value(id)
                out.name("boardId").value(boardId)
                out.name("savedAtMs").value(System.currentTimeMillis())
                out.name("latex").value(latex.trim().ifEmpty { null })
                out.name("strokes").beginArray()
                for (stroke in strokes) {
                    out.beginObject()
                    out.name("id").value(stroke.id)
                    out.name("brush").value(stroke.brush.type.name)
                    out.name("colorArgb").value(stroke.brush.colorArgb.toLong())
                    out.name("baseSize").value(stroke.brush.baseSize.toDouble())
                    out.name("opacity").value(stroke.brush.opacity.toDouble())
                    out.name("points").beginArray()
                    for (point in stroke.points) {
                        out.beginObject()
                        out.name("x").value(point.x)
                        out.name("y").value(point.y)
                        out.name("pressure").value(point.pressure.toDouble())
                        out.name("timestampMs").value(point.timestampMs)
                        out.endObject()
                    }
                    out.endArray()
                    out.endObject()
                }
                out.endArray()
                out.endObject()
            }
            Files.move(temp.toPath(), File(directory, "$id.json").toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
    }

    fun writeTo(output: OutputStream) {
        for (file in samples().sortedBy { it.name }) {
            file.inputStream().use { it.copyTo(output) }
            output.write(10)
        }
    }
}
