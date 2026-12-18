package com.infinitecanvas.board

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherIconTest {
    @Test
    fun bothLauncherMasksShowWhiteSumAndFractionOnDarkBackground() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (res in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = context.getDrawable(res) as AdaptiveIconDrawable
            val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 144, 144)
            icon.draw(Canvas(bitmap))
            // Середина знака суммы, единица, дробная черта и левая стойка n.
            for ((x, y) in listOf(53 to 72, 98 to 48, 98 to 72, 90 to 100)) {
                assertEquals("($x, $y)", Color.WHITE, bitmap.getPixel(x, y))
            }
            assertEquals(0xFF171717.toInt(), bitmap.getPixel(72, 72))
        }
    }
}
