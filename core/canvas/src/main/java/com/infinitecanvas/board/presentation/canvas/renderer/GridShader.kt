package com.infinitecanvas.board.presentation.canvas.renderer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi

/** One pass for dense grids. The two line coverages combine as source-over. */
@RequiresApi(33)
internal class GridShader {
    private val shader = RuntimeShader("""
        uniform float2 origin;
        uniform float2 spacing;
        layout(color) uniform half4 ink;

        half4 main(float2 p) {
            float2 cell = (p - origin) * spacing.y;
            float2 distancePx = abs(cell - floor(cell + 0.5)) * spacing.x;
            half2 a = half2(max(1.0 - distancePx, 0.0)) * ink.a;
            half alpha = a.x + a.y * (half(1.0) - a.x);
            return half4(ink.rgb * alpha, alpha);
        }
    """)
    private val paint = Paint().apply { shader = this@GridShader.shader }
    private var lastColor = 0
    private var initialized = false

    fun draw(canvas: Canvas, width: Float, height: Float, x: Float, y: Float, step: Float, color: Int) {
        if (!initialized || lastColor != color) {
            initialized = true
            shader.setColorUniform("ink", color)
            lastColor = color
        }
        shader.setFloatUniform("origin", x, y)
        shader.setFloatUniform("spacing", step, 1f / step)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}
