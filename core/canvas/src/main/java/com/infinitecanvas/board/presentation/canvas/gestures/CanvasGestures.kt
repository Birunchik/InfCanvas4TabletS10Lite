package com.infinitecanvas.board.presentation.canvas.gestures

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree
import kotlin.math.hypot

// minStepPx — в экранных px, переводим в мировые с лимитом 2.5: иначе на сильном
// зуме фильтр съедал бы точки. incrementalPath достраивает штрих без пересборки.
internal fun appendFilteredPoints(
    change: PointerInputChange,
    viewport: ViewportState,
    target: MutableList<StrokePoint>,
    minStepPx: Double = 4.0,
    incrementalPath: Path? = null
): Boolean {
    var added = false
    val minDistWorld = (minStepPx / viewport.scale.coerceAtLeast(0.25)).coerceAtMost(2.5)
    val basePressure = change.pressure.coerceIn(0.05f, 1f)

    // Сначала historical, затем текущая позиция: MotionEvent батчит промежуточные
    // точки, без них быстрый штрих получается угловатым.
    for (historical in change.historical) {
        val wx = viewport.screenToWorldX(historical.position.x)
        val wy = viewport.screenToWorldY(historical.position.y)
        if (shouldAddPoint(target, wx, wy, minDistWorld)) {
            if (incrementalPath != null) {
                if (target.isEmpty()) incrementalPath.moveTo(wx.toFloat(), wy.toFloat())
                else incrementalPath.lineTo(wx.toFloat(), wy.toFloat())
            }
            target.add(StrokePoint(wx, wy, basePressure, historical.uptimeMillis))
            added = true
        }
    }

    val wx = viewport.screenToWorldX(change.position.x)
    val wy = viewport.screenToWorldY(change.position.y)
    if (shouldAddPoint(target, wx, wy, minDistWorld)) {
        if (incrementalPath != null) {
            if (target.isEmpty()) incrementalPath.moveTo(wx.toFloat(), wy.toFloat())
            else incrementalPath.lineTo(wx.toFloat(), wy.toFloat())
        }
        target.add(StrokePoint(wx, wy, basePressure, change.uptimeMillis))
        added = true
    }
    return added
}

private fun shouldAddPoint(
    target: List<StrokePoint>,
    wx: Double,
    wy: Double,
    minDist: Double
): Boolean {
    if (target.isEmpty()) return true
    val last = target.last()
    return hypot(wx - last.x, wy - last.y) >= minDist
}

// Радиус ластика теперь зависит от размера кисти (6.1): база 4px → 18px на экране,
// что сохраняет прежний дефолтный размер ластика, а больший размер кисти даёт больший ластик.
internal fun eraserScreenRadiusPx(brushBaseSize: Float): Float =
    (brushBaseSize * ERASER_RADIUS_PER_BRUSH_PX).coerceAtLeast(4f)

internal const val ERASER_RADIUS_PER_BRUSH_PX = 4.5f

// Радиус ластика задан в экранных px и делится на scale: в world он растёт
// при отдалении, поэтому на экране ластик ощущается одинаково.
internal fun eraseAtScreenPosition(
    screenPos: Offset,
    viewport: ViewportState,
    quadtree: Quadtree,
    eraserScreenRadius: Float,
    candidatesBuffer: MutableList<Stroke>,
    hitIdsBuffer: MutableSet<Long>,
    onErase: (Set<Long>) -> Unit
) {
    val worldX = viewport.screenToWorldX(screenPos.x)
    val worldY = viewport.screenToWorldY(screenPos.y)
    val worldEraserRadius = eraserScreenRadius.toDouble() / viewport.scale.coerceAtLeast(0.15)
    val hitIds = quadtree.findHitStrokeIds(
        worldX = worldX,
        worldY = worldY,
        eraserRadius = worldEraserRadius,
        candidatesBuffer = candidatesBuffer,
        hitIdsBuffer = hitIdsBuffer
    )
    if (hitIds.isNotEmpty()) {
        onErase(hitIds)
    }
}

// Съедает события жеста до момента, пока не будут подняты все пальцы. Нужно модальным
// режимам (например, crop), которые намеренно игнорируют жест: иначе «лишний» up
// уйдёт соседним обработчикам или оставит указатель висеть.
internal suspend fun AwaitPointerEventScope.consumeUntilAllUp() {
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

// Выходим, как только появился стилус: пан начался пальцем, но перо должно рисовать,
// а не продолжать панорамирование. useCurrent=false — центроид не «прыгает».
internal suspend fun AwaitPointerEventScope.handleViewportPanZoom(
    isZoomLocked: () -> Boolean,
    onTransform: (panX: Float, panY: Float, zoom: Float, centroidX: Float, centroidY: Float) -> Unit
) {
    do {
        val event = awaitPointerEvent()
        val stylusAppeared = event.changes.any {
            it.type == PointerType.Stylus || it.type == PointerType.Eraser
        }
        if (stylusAppeared) break

        val rawZoom = event.calculateZoom()
        val pan = event.calculatePan()
        val centroid = event.calculateCentroid(useCurrent = false)
        val zoom = if (isZoomLocked()) 1f else rawZoom

        if (centroid != Offset.Unspecified && (zoom != 1f || pan != Offset.Zero)) {
            onTransform(pan.x, pan.y, zoom, centroid.x, centroid.y)
            // consume() обязателен: иначе родительские обработчики (например, скролл контейнера)
            // обработают тот же жест повторно.
            event.changes.forEach { it.consume() }
        }
    // Цикл до отпускания последнего пальца: добавление второго пальца меняет центроид,
    // и жест продолжается как pinch без перезапуска детектора.
    } while (event.changes.any { it.pressed })
}