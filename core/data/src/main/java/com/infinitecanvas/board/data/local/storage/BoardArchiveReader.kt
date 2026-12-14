package com.infinitecanvas.board.data.local.storage

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject

/** Версия ZIP-контейнера. Растёт только при изменении раскладки контейнера. */
internal const val CONTAINER_VERSION = 1

internal const val MANIFEST_ENTRY = "manifest.json"
internal const val BOARD_ENTRY = "board.bin"
internal const val IMAGES_DIR = "images/"

// Верхние границы на записи архива: мусор/злонамеренный файл не должен
// раздуть память при распаковке.
internal const val MAX_MANIFEST_BYTES = 64 * 1024
internal const val MAX_PAYLOAD_BYTES = 64 * 1024 * 1024
internal const val MAX_IMAGE_BYTES = 32 * 1024 * 1024

// Имя файла обязано быть простым именем без разделителей пути и без "..":
// иначе импорт смог бы выйти за пределы каталога доски (zip-slip).
internal fun isSafeFileName(name: String): Boolean {
    if (name.isEmpty() || name == "." || name == "..") return false
    if (name.contains('/') || name.contains('\\')) return false
    if (name.contains("..")) return false
    return true
}

internal object BoardArchiveReader {
    data class Container(
        val manifest: JSONObject,
        val boardBytes: ByteArray,
        val imageBytes: Map<String, ByteArray>
    )

    fun readContainer(source: InputStream): Container {
        var manifest: JSONObject? = null
        var boardBytes: ByteArray? = null
        val imageBytes = HashMap<String, ByteArray>()

        ZipInputStream(BufferedInputStream(source)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == MANIFEST_ENTRY ->
                        manifest = JSONObject(String(readEntryBytes(zip, MAX_MANIFEST_BYTES), Charsets.UTF_8))
                    name == BOARD_ENTRY ->
                        boardBytes = readEntryBytes(zip, MAX_PAYLOAD_BYTES)
                    name.startsWith(IMAGES_DIR) -> {
                        val fileName = name.removePrefix(IMAGES_DIR)
                        if (isSafeFileName(fileName)) {
                            imageBytes[fileName] = readEntryBytes(zip, MAX_IMAGE_BYTES)
                        }
                        // Записи с небезопасным именем игнорируем: они не попадут в ссылки payload.
                    }
                    else -> Unit // неизвестные записи игнорируем (расширяемость вперёд)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        return Container(
            manifest = manifest ?: throw IllegalArgumentException("missing manifest"),
            boardBytes = boardBytes ?: throw IllegalArgumentException("missing board.bin"),
            imageBytes = imageBytes
        )
    }

    private fun readEntryBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IllegalArgumentException("entry exceeds $maxBytes bytes")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
