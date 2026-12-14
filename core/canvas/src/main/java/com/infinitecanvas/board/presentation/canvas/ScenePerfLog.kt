package com.infinitecanvas.board.presentation.canvas

import android.util.Log
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.presentation.canvas.raster.BoardRasterCache
import com.infinitecanvas.board.presentation.canvas.raster.worldBoundsOf
import java.util.Locale

internal const val SCENE_PERF_TAG = "InfCanvasPerf"

/**
 * Контекст сцены для замеров производительности.
 *
 * `dumpsys gfxinfo` не говорит, при каком масштабе и плотности штрихов получены цифры,
 * поэтому фазы A/B/C невозможно сравнить между прогонами. Во время жеста
 * `InfiniteCanvasView` пишет такую строку в logcat (раз в 500 мс).
 *
 * Включается системным свойством (по умолчанию выключено, в release ничего не пишется):
 * `adb shell setprop log.tag.InfCanvasPerf DEBUG`.
 */
internal fun isScenePerfEnabled(): Boolean =
    Log.isLoggable(SCENE_PERF_TAG, Log.DEBUG)

internal fun logScenePerf(line: String) {
    if (isScenePerfEnabled()) {
        Log.d(SCENE_PERF_TAG, line)
    }
}

/**
 * Форматирует строку контекста. Чистая функция — на ней держится юнит-тест.
 *
 * `rasterAllowed` — политика `BoardRasterCache.canRasterize` включила мировой растр;
 * `screenRasterAllowed` — разрешены тайлы;
 * `lodWidthPx`/`screenWidthPx` — ширина LOD или покрытого тайлами экрана;
 * `dragRasterReady` — готов ли фон драга (актуально только при `dragging`);
 * `graceActive` — показывается ли снимок «грациозного отпускания».
 */
internal fun formatScenePerfLine(
    scale: Double,
    visibleStrokes: Int,
    selectedStrokes: Int,
    dragging: Boolean,
    rasterAllowed: Boolean,
    screenRasterAllowed: Boolean,
    lodWidthPx: Int?,
    screenWidthPx: Int?,
    dragRasterReady: Boolean,
    graceActive: Boolean
): String {
    val mode = when {
        dragging && dragRasterReady -> "drag-raster"
        dragging -> "drag-vector"
        lodWidthPx != null -> "lod"
        screenWidthPx != null -> "tiles"
        graceActive -> "grace"
        rasterAllowed || screenRasterAllowed -> "raster-pending"
        else -> "vector"
    }
    return String.format(
        Locale.US,
        "scale=%.3f visible=%d selected=%d dragging=%b raster=%b screen=%b " +
            "lod=%s screenPx=%s dragRaster=%b grace=%b mode=%s",
        scale,
        visibleStrokes,
        selectedStrokes,
        dragging,
        rasterAllowed,
        screenRasterAllowed,
        lodWidthPx?.toString() ?: "none",
        screenWidthPx?.toString() ?: "none",
        dragRasterReady,
        graceActive,
        mode
    )
}

/** Количество штрихов в видимой области мира — для контекста замера (не для draw-фазы). */
internal fun countVisibleStrokes(
    quadtree: Quadtree,
    viewport: ViewportState,
    widthPx: Int,
    heightPx: Int,
    buffer: MutableList<Stroke>
): Int {
    if (widthPx <= 0 || heightPx <= 0) {
        buffer.clear()
        return 0
    }
    quadtree.query(
        viewport.worldBoundsOf(
            leftPx = 0f,
            topPx = 0f,
            rightPx = widthPx.toFloat(),
            bottomPx = heightPx.toFloat()
        ),
        buffer
    )
    return buffer.size
}
