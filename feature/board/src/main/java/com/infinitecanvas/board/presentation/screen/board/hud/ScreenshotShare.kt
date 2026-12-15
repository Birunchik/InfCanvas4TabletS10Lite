package com.infinitecanvas.board.presentation.screen.board.hud

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import com.infinitecanvas.feature.board.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal suspend fun shareScreenshot(context: Context, image: ImageBitmap) {
    try {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "shared_boards/screenshots").apply { mkdirs() }
            // Получатель может открыть URI после закрытия системного меню.
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
            val file = File.createTempFile("InfCanvas-", ".png", dir)
            file.outputStream().use { check(image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        context.startActivity(screenshotChooser(uri, context.getString(R.string.screenshot_share)))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Toast.makeText(context, R.string.screenshot_error, Toast.LENGTH_SHORT).show()
    }
}

internal fun screenshotChooser(uri: Uri, title: String): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("InfCanvas", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, title)
}
