package com.infinitecanvas.board.presentation.canvas

import android.graphics.Bitmap
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.CropRect
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.port.ImageStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BoardPhotoResolutionTest {
    @get:Rule val folder = TemporaryFolder()
    private val photo = BoardImage(1, "a.jpg", WorldBounds(0.0, 0.0, 100.0, 50.0))

    private fun TestScope.cache(kb: Int = 4096): BoardImageCache {
        val file = folder.newFile()
        val bitmap = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        val store = mockk<ImageStore>()
        every { store.fileFor(any(), any()) } returns file
        return BoardImageCache(store, this, {}, ioDispatcher = StandardTestDispatcher(testScheduler), maxCacheKb = kb)
    }

    @Test
    fun warmPinchSkipsImageTraversalUntilSettleAndRecoversAfterEviction() = runTest {
        val cache = cache(24)
        var reads = 0
        val images = object : AbstractList<BoardImage>() {
            override val size = 1
            override fun get(index: Int): BoardImage {
                require(index == 0)
                reads++
                return photo
            }
        }
        fun frame(scale: Double, moving: Boolean) {
            cache.prepare(1, images, ViewportState(scale = scale), 800, 600, moving)
            advanceUntilIdle()
        }
        frame(1.0, false)
        frame(1.1, true)
        reads = 0
        frame(1.2, true)
        assertEquals(0, reads)
        frame(1.2, false)
        assertTrue(reads > 0)
        frame(1.1, true)
        cache.getOrLoad(1, "other.jpg")
        advanceUntilIdle()
        assertNull(cache.cached(1, photo.fileName))
        frame(1.0, true)
        assertEquals(100, cache.cached(1, photo.fileName)?.width)
    }

    @Test
    fun nextPinchCancelsPendingResolutionUpgrade() = runTest {
        val cache = cache()
        val images = listOf(photo)
        fun frame(scale: Double, moving: Boolean) =
            cache.prepare(1, images, ViewportState(scale = scale), 800, 600, moving)
        frame(1.0, false)
        advanceUntilIdle()
        val preview = cache.cached(1, photo.fileName)
        assertEquals(100, preview?.width)
        frame(5.0, true)
        frame(5.0, false)
        frame(4.0, true)
        advanceUntilIdle()
        assertSame(preview, cache.cached(1, photo.fileName))
        frame(4.0, false)
        advanceUntilIdle()
        assertEquals(400, cache.cached(1, photo.fileName)?.width)
    }

    @Test
    fun keepsPreviewDuringPinchThenUpgradesAndShrinks() = runTest {
        val cache = cache()
        fun zoom(scale: Double, moving: Boolean = false) {
            cache.prepare(1, listOf(photo), ViewportState(scale = scale), 800, 600, moving)
            advanceUntilIdle()
        }
        zoom(1.0)
        val preview = cache.cached(1, photo.fileName)
        assertEquals(100, preview?.width)
        zoom(5.0, true)
        assertSame(preview, cache.cached(1, photo.fileName))
        zoom(5.0)
        assertEquals(800, cache.cached(1, photo.fileName)?.width)
        zoom(1.0)
        assertEquals(100, cache.cached(1, photo.fileName)?.width)
        assertTrue(cache.sizeKb() < 32)
    }

    @Test
    fun pinnedCropUsesScreenSizeAndSharedFileUsesLargestRequest() = runTest {
        val cache = cache()
        val crop = photo.copy(id = 2, isPinned = true, cropRect = CropRect(maxU = .25f, maxV = .25f))
        val hidden = photo.copy(id = 3, fileName = "hidden", bounds = WorldBounds(-900.0, -900.0, -800.0, -850.0))
        cache.prepare(1, listOf(crop, photo, hidden), ViewportState(scale = .5), 800, 600, false)
        advanceUntilIdle()
        assertEquals(400, cache.cached(1, photo.fileName)?.width)
        assertNull(cache.cached(1, hidden.fileName))
        assertEquals(1, cache.cachedEntryCount())
    }

    @Test
    fun fitsNewVisibleFilesAndEvictsRemovedImages() = runTest {
        val cache = cache(400)
        val large = photo.copy(bounds = WorldBounds(0.0, 0.0, 400.0, 200.0))
        val other = large.copy(id = 2, fileName = "b.jpg")
        fun show(vararg images: BoardImage) {
            cache.prepare(1, images.toList(), ViewportState(), 800, 600, false)
            advanceUntilIdle()
        }
        show(large)
        assertEquals(400, cache.cached(1, large.fileName)?.width)
        show(large, other)
        assertEquals(200, cache.cached(1, large.fileName)?.width)
        assertEquals(200, cache.cached(1, other.fileName)?.width)
        assertTrue(cache.sizeKb() <= 400)
        show(other)
        assertEquals(1, cache.cachedEntryCount())
        assertEquals(400, cache.cached(1, other.fileName)?.width)
    }

    @Test
    fun switchingBoardsDiscardsQueuedWorkAndSharesBudgetAcrossVisibleFiles() = runTest {
        val cache = cache(200)
        val camera = ViewportState(scale = 8.0)
        cache.prepare(1, listOf(photo), camera, 800, 600, false)
        val pair = listOf(photo, photo.copy(id = 2, fileName = "b.jpg"))
        cache.prepare(2, pair, camera, 800, 600, false)
        advanceUntilIdle()
        assertNull(cache.cached(1, photo.fileName))
        for (image in pair) assertEquals(200, cache.cached(2, image.fileName)?.width)
        assertTrue(cache.sizeKb() <= 200)
        cache.prepare(2, emptyList(), camera, 800, 600, false)
        assertEquals(0, cache.sizeKb())
    }
}
