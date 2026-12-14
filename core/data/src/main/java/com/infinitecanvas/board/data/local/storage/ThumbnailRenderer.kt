package com.infinitecanvas.board.data.local.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.port.ImageStore
import kotlin.math.min

internal class ThumbnailRenderer(private val imageStore: ImageStore) {
    fun render(boardId: Long, strokes: List<Stroke>, worldImages: List<BoardImage>): Bitmap? {
        // Кадрируем по содержимому, а не по viewport: превью должно быть читаемым
        // независимо от того, куда был сдвинут холст в момент сохранения.
        // 1. Вычисляем общий WorldBounds по штрихам и незакреплённым изображениям
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY

        for (i in strokes.indices) {
            val b = strokes[i].bounds
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
        }
        for (i in worldImages.indices) {
            val b = worldImages[i].bounds
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
        }

        if (!minX.isFinite() || !minY.isFinite()) return null

        // Минимум 32 world units защищает от деления на ~0, когда на доске одна
        // точка или крошечный штрих.
        val contentW = (maxX - minX).coerceAtLeast(32.0)
        val contentH = (maxY - minY).coerceAtLeast(32.0)

        // bitmap освобождается при ошибке: при исключении иначе утечёт native-память,
        // а генерация вызывается часто при автосохранении.
        val bitmap = createBitmap(THUMB_WIDTH, THUMB_HEIGHT)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xFFF8F9FA.toInt())
            drawSubtleGrid(canvas)

            val usableW = THUMB_WIDTH - PADDING_PX * 2f
            val usableH = THUMB_HEIGHT - PADDING_PX * 2f
            // contain-вписывание: min по осям, чтобы содержимое влезло целиком.
            // clamp 0.02..2.5 страхует от экстремальных мировых координат.
            val scale = min(usableW / contentW.toFloat(), usableH / contentH.toFloat())
                .coerceIn(0.02f, 2.5f)

            val scaledW = contentW.toFloat() * scale
            val scaledH = contentH.toFloat() * scale
            // Центрируем содержимое в 480×300 и сдвигаем на -min*scale: вместе с
            // translate/scale ниже это и есть отображение world → пиксели превью.
            val offsetX = (THUMB_WIDTH - scaledW) * 0.5f - (minX.toFloat() * scale)
            val offsetY = (THUMB_HEIGHT - scaledH) * 0.5f - (minY.toFloat() * scale)

            canvas.withTranslation(offsetX, offsetY) {
                scale(scale, scale)

                // inSampleSize=4 достаточен для 480 px и экономит память; subBitmap
                // освобождается в finally, иначе при сотнях картинок будет OOM.
                // 2. Сначала рисуем незакреплённые изображения (под штрихами)
                val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
                val dstRect = RectF()
                val sampleOpts = BitmapFactory.Options().apply { inSampleSize = 4 }

                for (i in worldImages.indices) {
                    val img = worldImages[i]
                    val file = imageStore.fileFor(boardId, img.fileName)
                    if (!file.exists()) continue
                    val subBitmap =
                        BitmapFactory.decodeFile(file.absolutePath, sampleOpts) ?: continue
                    try {
                        dstRect.set(
                            img.bounds.minX.toFloat(),
                            img.bounds.minY.toFloat(),
                            img.bounds.maxX.toFloat(),
                            img.bounds.maxY.toFloat()
                        )
                        drawBitmap(subBitmap, null, dstRect, bitmapPaint)
                    } finally {
                        subBitmap.recycle()
                    }
                }

                // Порядок слоёв повторяет холст: изображения под штрихами. Менять
                // порядок нельзя — превью станет непохожим на доску.
                // 3. Поверх изображений рисуем штрихи
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                }
                val reusablePath = Path()

                for (i in strokes.indices) {
                    // invScale компенсирует canvas.scale: minVisibleWidth задаётся
                    // в пикселях превью, чтобы тонкие штрихи не исчезали.
                    ThumbnailStrokeRenderer.draw(
                        canvas = this,
                        stroke = strokes[i],
                        strokePaint = strokePaint,
                        fillPaint = fillPaint,
                        path = reusablePath,
                        invScale = 1f / scale
                    )
                }
            }
            return bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    private fun drawSubtleGrid(canvas: Canvas) {
        val gridPaint = Paint().apply {
            color = 0xFFE6E9EE.toInt()
            strokeWidth = 1f
        }
        val step = 30f
        var x = step
        while (x < THUMB_WIDTH) {
            canvas.drawLine(x, 0f, x, THUMB_HEIGHT.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < THUMB_HEIGHT) {
            canvas.drawLine(0f, y, THUMB_WIDTH.toFloat(), y, gridPaint)
            y += step
        }
    }

    private companion object {
        // 480×300 — целевой размер карточки в UI; менять только вместе с версткой.
        const val THUMB_WIDTH = 480
        const val THUMB_HEIGHT = 300
        const val PADDING_PX = 24f
    }
}
