package com.infinitecanvas.board.data.local.storage

import android.content.Context
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.Brush
import com.infinitecanvas.board.domain.model.BrushType
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Бросается при несовпадении MAGIC или номера версии доски.
 *
 * [unsupportedVersion] разделяет «файл чужой версии» (true) от «битый MAGIC» (false):
 * импорт контейнера должен показать разные ошибки, хотя обычное чтение доски
 * и в том, и в другом случае возвращает пустую доску.
 */
internal class BoardFormatException(
    val unsupportedVersion: Boolean
) : IOException(if (unsupportedVersion) "unsupported board version" else "bad board magic")

/**
  Высокоскоростное бинарное хранилище геометрии досок и метаданных изображений.
 *
 * Формат: DataOutputStream (big-endian), порядок полей фиксирован. Поддерживается
 * только текущая версия раскладки — обратная совместимость удалена.
 *
 * Тип кисти пишется стабильным кодом (не `ordinal`): перестановка констант
 * `BrushType` не меняет смысл уже сохранённых досок. Неизвестный/устаревший
 * код читается как ручка (BALLPOINT).
 */
class BoardFileStorage(context: Context) {

    private val boardsDir = File(context.filesDir, "boards").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "thumbnails").apply { mkdirs() }

    data class StoredCanvasPayload(
        val strokes: List<Stroke>,
        val images: List<BoardImage>,
        val viewport: ViewportState,
        val settings: BoardSettings = BoardSettings()
    )

    fun getThumbnailFile(boardId: Long): File = File(thumbsDir, "thumb_$boardId.webp")

    internal fun getBoardFile(boardId: Long): File = File(boardsDir, "board_$boardId.bin")

    // Запись идёт в .tmp и только потом заменяет целевой файл: обрыв не оставит
    // полузаписанный .bin. fsync нет — при потере питания можно потерять последнюю
    // запись, а окно между delete и renameTo не атомарно.
    suspend fun writeBoardPayload(
        boardId: Long,
        strokes: List<Stroke>,
        images: List<BoardImage>,
        viewport: ViewportState,
        settings: BoardSettings = BoardSettings()
    ) = withContext(Dispatchers.IO) {
        val targetFile = getBoardFile(boardId)
        val tempFile = File(boardsDir, "board_$boardId.tmp")

        DataOutputStream(BufferedOutputStream(FileOutputStream(tempFile), 32 * 1024)).use { out ->
            writePayload(out, strokes, images, viewport, settings)
            out.flush()
        }

        if (targetFile.exists()) {
            targetFile.delete()
        }
        tempFile.renameTo(targetFile)
    }

    /**
     * Кодирует payload в поток в фиксированном порядке полей. Выделено отдельно от
     * [writeBoardPayload], чтобы импорт контейнера мог переиспользовать тот же
     * единственный кодек, а не дублировать раскладку.
     */
    internal fun writePayload(
        out: DataOutputStream,
        strokes: List<Stroke>,
        images: List<BoardImage>,
        viewport: ViewportState,
        settings: BoardSettings
    ) {
        // Порядок полей — часть контракта файла: viewport → штрихи → изображения → настройки.
        // Тип кисти — стабильный код (см. brushTypeCode), а не ordinal.
        out.writeInt(MAGIC_HEADER)
        out.writeInt(FORMAT_VERSION)

        // ViewportState
        out.writeDouble(viewport.offsetX)
        out.writeDouble(viewport.offsetY)
        out.writeDouble(viewport.scale)

        // Штрихи
        out.writeInt(strokes.size)
        for (i in strokes.indices) {
            val s = strokes[i]
            out.writeLong(s.id)

            out.writeInt(brushTypeCode(s.brush.type))
            out.writeInt(s.brush.colorArgb)
            out.writeFloat(s.brush.baseSize)
            out.writeFloat(s.brush.opacity)

            out.writeDouble(s.bounds.minX)
            out.writeDouble(s.bounds.minY)
            out.writeDouble(s.bounds.maxX)
            out.writeDouble(s.bounds.maxY)

            val pts = s.points
            out.writeInt(pts.size)
            for (j in pts.indices) {
                val p = pts[j]
                out.writeDouble(p.x)
                out.writeDouble(p.y)
                out.writeFloat(p.pressure)
                out.writeLong(p.timestampMs)
            }
        }

        // Изображения
        out.writeInt(images.size)
        for (i in images.indices) {
            val img = images[i]
            out.writeLong(img.id)
            out.writeUTF(img.fileName)
            out.writeDouble(img.bounds.minX)
            out.writeDouble(img.bounds.minY)
            out.writeDouble(img.bounds.maxX)
            out.writeDouble(img.bounds.maxY)
            out.writeInt(img.zIndex)
            out.writeBoolean(img.isPinned)
            out.writeFloat(img.cropRect.minU)
            out.writeFloat(img.cropRect.minV)
            out.writeFloat(img.cropRect.maxU)
            out.writeFloat(img.cropRect.maxV)
        }

        // Настройки доски (палитра + размер кисти) — в конце, после изображений.
        val palette = settings.palette
        out.writeInt(palette.size)
        for (i in palette.indices) {
            out.writeInt(palette[i])
        }
        out.writeFloat(settings.brushSize)
    }

    // Неверный MAGIC или несовпадающая версия не бросают исключение, а дают пустую
    // доску: приложение должно открыться даже при повреждённом хранилище.
    // Обрезанный файл так не обрабатывается — чтение упадёт с EOFException.
    suspend fun readBoardPayload(boardId: Long): StoredCanvasPayload = withContext(Dispatchers.IO) {
        val file = getBoardFile(boardId)
        if (!file.exists() || file.length() == 0L) {
            return@withContext StoredCanvasPayload(emptyList(), emptyList(), ViewportState())
        }

        DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { input ->
            try {
                readPayloadStrict(input)
            } catch (e: BoardFormatException) {
                // Неверный MAGIC/версия → пустая доска. EOFException не ловим
                // намеренно: обрезанный файл должен всплыть, а не прикинуться пустым.
                StoredCanvasPayload(emptyList(), emptyList(), ViewportState())
            }
        }
    }

    /**
     * Строгий декодер payload: бросает [BoardFormatException] при неверном MAGIC/версии
     * и EOFException при обрезанном файле. Используется импортом контейнера, где
     * «чужая версия» обязана быть ошибкой, а не молчаливой пустой доской.
     */
    internal fun readPayloadStrict(input: DataInputStream): StoredCanvasPayload {
        val magic = input.readInt()
        if (magic != MAGIC_HEADER) {
            throw BoardFormatException(unsupportedVersion = false)
        }
        val version = input.readInt()
        if (version != FORMAT_VERSION) {
            throw BoardFormatException(unsupportedVersion = true)
        }

        val viewport = ViewportState(
            offsetX = input.readDouble(),
            offsetY = input.readDouble(),
            scale = input.readDouble()
        )

        // coerceIn: без clamp на мусорный счётчик ArrayList(huge) бросит
        // OOM/IllegalCapacity до того, как EOFException поймает мусор.
        val strokeCount = input.readInt().coerceIn(0, MAX_STROKE_COUNT)
        val strokes = ArrayList<Stroke>(strokeCount)
        // One bounded scratch buffer per document. ByteBuffer defaults to
        // big-endian, matching DataOutputStream, including unaligned longs.
        val block = if (strokeCount > 0) ByteBuffer.allocate(POINTS_PER_BLOCK * POINT_BYTES) else null

        for (i in 0 until strokeCount) {
            val id = input.readLong()
            val rawTypeCode = input.readInt()
            val colorArgb = input.readInt()
            val baseSize = input.readFloat()
            val opacity = input.readFloat()

            val brush = Brush(
                type = brushTypeFromCode(rawTypeCode),
                colorArgb = colorArgb,
                baseSize = baseSize,
                opacity = opacity
            )

            val bounds = WorldBounds(
                minX = input.readDouble(),
                minY = input.readDouble(),
                maxX = input.readDouble(),
                maxY = input.readDouble()
            )

            val pointCount = input.readInt().coerceIn(0, MAX_POINT_COUNT)
            val points = ArrayList<StrokePoint>(pointCount)
            while (points.size < pointCount) {
                val count = minOf(pointCount - points.size, POINTS_PER_BLOCK)
                val buffer = checkNotNull(block)
                input.readFully(buffer.array(), 0, count * POINT_BYTES)
                buffer.rewind()
                repeat(count) {
                    points.add(StrokePoint(buffer.double, buffer.double, buffer.float, buffer.long))
                }
            }

            strokes.add(
                Stroke(
                    id = id,
                    points = points,
                    brush = brush,
                    bounds = bounds
                )
            )
        }

        val imageCount = input.readInt().coerceIn(0, MAX_IMAGE_COUNT)
        val images = ArrayList<BoardImage>(imageCount)
        for (i in 0 until imageCount) {
            images.add(
                BoardImage(
                    id = input.readLong(),
                    fileName = input.readUTF(),
                    bounds = WorldBounds(
                        minX = input.readDouble(),
                        minY = input.readDouble(),
                        maxX = input.readDouble(),
                        maxY = input.readDouble()
                    ),
                    zIndex = input.readInt(),
                    isPinned = input.readBoolean(),
                    cropRect = CropRect(
                        minU = input.readFloat(),
                        minV = input.readFloat(),
                        maxU = input.readFloat(),
                        maxV = input.readFloat()
                    )
                )
            )
        }

        // Настройки доски идут после изображений; отсутствие секции в повреждённом
        // файле приведёт к EOFException, а не к молчаливому пустому значению.
        val paletteCount = input.readInt().coerceIn(0, MAX_PALETTE_COUNT)
        val palette = ArrayList<Int>(paletteCount)
        for (i in 0 until paletteCount) {
            palette.add(input.readInt())
        }
        val brushSize = input.readFloat()
        val settings = BoardSettings(
            palette = palette.ifEmpty { BoardSettings.DEFAULT_PALETTE },
            brushSize = brushSize.coerceIn(MIN_BRUSH_SIZE, MAX_BRUSH_SIZE)
        )

        return StoredCanvasPayload(strokes = strokes, images = images, viewport = viewport, settings = settings)
    }

    suspend fun deleteBoardFiles(boardId: Long) = withContext(Dispatchers.IO) {
        getBoardFile(boardId).delete()
        getThumbnailFile(boardId).delete()
    }

    // MAGIC — "ICB1" в big-endian. FORMAT_VERSION — единственная поддерживаемая
    // раскладка; файлы с другим номером версии читаются как пустая доска.
    // v2 добавил в конец (после изображений) настройки доски (палитра + размер кисти)
    // и cropRect к каждой картинке. Совместимость с v1 не поддерживается намеренно.
    private companion object {
        const val MAGIC_HEADER = 0x49434231 // "ICB1"
        const val FORMAT_VERSION = 2
        const val POINT_BYTES = 8 + 8 + 4 + 8 // x, y, pressure, timestampMs
        const val POINTS_PER_BLOCK = 1024

        // Верхние границы для счётчиков из файла. Реальные доски далеко ниже,
        // но и мусор из повреждённого файла не должен приводить к OOM.
        const val MAX_STROKE_COUNT = 1_000_000
        const val MAX_POINT_COUNT = 1_000_000
        const val MAX_IMAGE_COUNT = 10_000
        const val MAX_PALETTE_COUNT = 10

        // Клампы настроек, читаемых из файла.
        const val MIN_BRUSH_SIZE = 4f
        const val MAX_BRUSH_SIZE = 32f

        // Стабильные коды типов кистей в файле. НЕ ordinal: enum можно переставлять.
        // Код 3 сохранён за выделителем, чтобы старые доски читались без миграции.
        const val CODE_BALLPOINT = 0
        const val CODE_HIGHLIGHTER = 3

        fun brushTypeCode(type: BrushType): Int = when (type) {
            BrushType.BALLPOINT -> CODE_BALLPOINT
            BrushType.HIGHLIGHTER -> CODE_HIGHLIGHTER
        }

        // Неизвестный/устаревший код → ручка: старые доски не теряют штрихи.
        fun brushTypeFromCode(code: Int): BrushType = when (code) {
            CODE_HIGHLIGHTER -> BrushType.HIGHLIGHTER
            else -> BrushType.BALLPOINT
        }
    }
}
