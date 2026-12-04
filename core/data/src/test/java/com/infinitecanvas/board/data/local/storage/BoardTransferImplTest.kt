package com.infinitecanvas.board.data.local.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.infinitecanvas.board.data.local.db.AppDatabase
import com.infinitecanvas.board.data.local.db.BoardDao
import com.infinitecanvas.board.data.local.db.BoardEntity
import com.infinitecanvas.board.data.local.db.FolderEntity
import com.infinitecanvas.board.data.testing.testImage
import com.infinitecanvas.board.data.testing.testStroke
import com.infinitecanvas.board.data.testing.testViewport
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.BoardSettings
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.port.BoardExportResult
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.BoardTransferError
import com.infinitecanvas.board.domain.port.ImageStore
import io.mockk.coEvery
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class BoardTransferImplTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var dao: BoardDao
    private lateinit var fileStorage: BoardFileStorage
    private lateinit var imageStore: ImageStore
    private lateinit var thumbnailer: BoardThumbnailer
    private lateinit var transfer: BoardTransferImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = db.boardDao()
        fileStorage = BoardFileStorage(context)
        imageStore = ImageAssetStorage(context)
        thumbnailer = mockk(relaxed = true)
        coEvery { thumbnailer.generateAndSave(any(), any(), any()) } returns "/fake/thumb.webp"
        transfer = BoardTransferImpl(context, dao, fileStorage, imageStore, thumbnailer)
    }

    @After
    fun tearDown() { db.close() }

    // ── Хелперы ──

    private data class Seeded(
        val boardId: Long,
        val strokes: List<Stroke>,
        val images: List<BoardImage>,
        val viewport: ViewportState,
        val settings: BoardSettings
    )

    private suspend fun seedBoard(title: String, folderId: Long? = null): Seeded {
        val strokes = listOf(
            testStroke(id = 1L),
            testStroke(id = 2L, brush = testStroke().brush.copy(opacity = 0.5f))
        )
        val images = listOf(
            testImage(id = 10L, fileName = "a.webp"),
            testImage(
                id = 11L,
                fileName = "b.webp",
                isPinned = true,
                zIndex = 4,
                cropRect = CropRect(0.1f, 0.2f, 0.9f, 0.8f)
            )
        )
        val viewport = testViewport(offsetX = 12.5, offsetY = -3.5, scale = 1.75)
        val settings = BoardSettings(
            palette = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()),
            brushSize = 16f
        )
        val id = dao.insertBoard(
            BoardEntity(folderId = folderId, title = title, updatedAt = 1L, strokesCount = strokes.size)
        )
        fileStorage.writeBoardPayload(id, strokes, images, viewport, settings)
        for (img in images) {
            imageStore.fileFor(id, img.fileName).writeBytes("img-${img.fileName}".toByteArray())
        }
        return Seeded(id, strokes, images, viewport, settings)
    }

    private suspend fun exportToTemp(boardId: Long): File {
        val tmp = File.createTempFile("icb_export_", ".infcanvas")
        FileOutputStream(tmp).use { out ->
            assertThat(transfer.exportBoardTo(out, boardId)).isEqualTo(BoardExportResult.Success)
        }
        return tmp
    }

    private suspend fun importFromFile(file: File, folderId: Long? = null): BoardImportResult =
        FileInputStream(file).use { transfer.importBoardFrom(it, folderId) }

    private fun payloadBytes(
        strokes: List<Stroke>,
        images: List<BoardImage>,
        viewport: ViewportState = testViewport(),
        settings: BoardSettings = BoardSettings()
    ): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { fileStorage.writePayload(it, strokes, images, viewport, settings) }
        return bos.toByteArray()
    }

    private fun buildContainer(
        containerVersion: Int,
        title: String,
        boardBytes: ByteArray,
        images: Map<String, ByteArray>
    ): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            val manifest = JSONObject().apply {
                put("containerVersion", containerVersion)
                put("title", title)
                put("exportedAt", 0L)
            }.toString()
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("board.bin"))
            zip.write(boardBytes)
            zip.closeEntry()

            for ((name, bytes) in images) {
                zip.putNextEntry(ZipEntry("images/$name"))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    // ── Тесты ──

    @Test
    fun `export then import preserves content and copies images`() = runTest {
        val seeded = seedBoard("Круглая доска")
        val archive = exportToTemp(seeded.boardId)

        val result = importFromFile(archive) as BoardImportResult.Success
        assertThat(result.boardId).isNotEqualTo(seeded.boardId)

        val payload = fileStorage.readBoardPayload(result.boardId)
        assertThat(payload.strokes).containsExactlyElementsIn(seeded.strokes)
        assertThat(payload.images).containsExactlyElementsIn(seeded.images)
        assertThat(payload.viewport).isEqualTo(seeded.viewport)
        assertThat(payload.settings).isEqualTo(seeded.settings)

        // Файлы картинок скопированы под новым boardId с тем же содержимым.
        for (img in seeded.images) {
            val imported = imageStore.fileFor(result.boardId, img.fileName)
            assertThat(imported.exists()).isTrue()
            assertThat(imported.readBytes())
                .isEqualTo(imageStore.fileFor(seeded.boardId, img.fileName).readBytes())
        }

        val row = dao.getBoardById(result.boardId)!!
        assertThat(row.title).isEqualTo("Круглая доска (2)")
        assertThat(row.strokesCount).isEqualTo(2)
        assertThat(row.thumbnailPath).isEqualTo("/fake/thumb.webp")
    }

    @Test
    fun `exportBoard to File writes importable archive`() = runTest {
        val seeded = seedBoard("Файловая доска")
        val out = File.createTempFile("icb_share_", ".infcanvas")

        assertThat(transfer.exportBoard(seeded.boardId, out)).isEqualTo(BoardExportResult.Success)
        assertThat(out.exists()).isTrue()
        assertThat(out.length()).isGreaterThan(0L)

        val result = importFromFile(out) as BoardImportResult.Success
        assertThat(result.boardId).isNotEqualTo(seeded.boardId)
        assertThat(fileStorage.readBoardPayload(result.boardId).strokes)
            .containsExactlyElementsIn(seeded.strokes)
    }

    @Test
    fun `import dedupes title on conflict`() = runTest {
        val seeded = seedBoard("Доска")
        val archive = exportToTemp(seeded.boardId)

        val first = importFromFile(archive) as BoardImportResult.Success
        assertThat(dao.getBoardById(first.boardId)!!.title).isEqualTo("Доска (2)")

        val second = importFromFile(archive) as BoardImportResult.Success
        assertThat(dao.getBoardById(second.boardId)!!.title).isEqualTo("Доска (3)")
    }

    @Test
    fun `import assigns folderId`() = runTest {
        val folderId = dao.insertFolder(FolderEntity(name = "F"))
        val seeded = seedBoard("B")
        val archive = exportToTemp(seeded.boardId)

        val result = importFromFile(archive, folderId) as BoardImportResult.Success
        assertThat(dao.getBoardById(result.boardId)!!.folderId).isEqualTo(folderId)
    }

    @Test
    fun `export missing board returns BOARD_NOT_FOUND`() = runTest {
        val tmp = File.createTempFile("icb_export_", ".infcanvas")
        FileOutputStream(tmp).use { out ->
            assertThat(transfer.exportBoardTo(out, 999_999L))
                .isEqualTo(BoardExportResult.Failed(BoardTransferError.BOARD_NOT_FOUND))
        }
    }

    @Test
    fun `import non-zip bytes returns CORRUPTED_FILE`() = runTest {
        val tmp = File.createTempFile("icb_import_", ".infcanvas")
        tmp.writeBytes("this is not a zip".toByteArray())

        assertThat(importFromFile(tmp))
            .isEqualTo(BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE))
    }

    @Test
    fun `import wrong container version returns UNSUPPORTED_VERSION`() = runTest {
        val container = buildContainer(
            containerVersion = 99,
            title = "X",
            boardBytes = payloadBytes(emptyList(), emptyList()),
            images = emptyMap()
        )
        val tmp = File.createTempFile("icb_import_", ".infcanvas")
        tmp.writeBytes(container)

        assertThat(importFromFile(tmp))
            .isEqualTo(BoardImportResult.Failed(BoardTransferError.UNSUPPORTED_VERSION))
    }

    @Test
    fun `import wrong board version returns UNSUPPORTED_VERSION`() = runTest {
        // board.bin с корректным MAGIC, но версией 99 — readPayloadStrict бросит unsupported.
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { it.writeInt(0x49434231); it.writeInt(99) }
        val container = buildContainer(
            containerVersion = 1,
            title = "X",
            boardBytes = bos.toByteArray(),
            images = emptyMap()
        )
        val tmp = File.createTempFile("icb_import_", ".infcanvas")
        tmp.writeBytes(container)

        assertThat(importFromFile(tmp))
            .isEqualTo(BoardImportResult.Failed(BoardTransferError.UNSUPPORTED_VERSION))
    }

    @Test
    fun `import with missing image file returns CORRUPTED_FILE`() = runTest {
        val boardBytes = payloadBytes(
            strokes = listOf(testStroke(id = 1L)),
            images = listOf(testImage(id = 10L, fileName = "a.webp"))
        )
        val container = buildContainer(
            containerVersion = 1,
            title = "X",
            boardBytes = boardBytes,
            images = emptyMap() // файла images/a.webp нет
        )
        val tmp = File.createTempFile("icb_import_", ".infcanvas")
        tmp.writeBytes(container)

        assertThat(importFromFile(tmp))
            .isEqualTo(BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE))
    }

    @Test
    fun `import with path traversal fileName returns CORRUPTED_FILE`() = runTest {
        val boardBytes = payloadBytes(
            strokes = listOf(testStroke(id = 1L)),
            images = listOf(testImage(id = 10L, fileName = "../evil"))
        )
        val container = buildContainer(
            containerVersion = 1,
            title = "X",
            boardBytes = boardBytes,
            images = mapOf("../evil" to byteArrayOf(1))
        )
        val tmp = File.createTempFile("icb_import_", ".infcanvas")
        tmp.writeBytes(container)

        assertThat(importFromFile(tmp))
            .isEqualTo(BoardImportResult.Failed(BoardTransferError.CORRUPTED_FILE))
    }
}
