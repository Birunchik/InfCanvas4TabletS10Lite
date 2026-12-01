package com.infinitecanvas.board.presentation.canvas.gestures

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import com.infinitecanvas.board.domain.model.CanvasTool
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.spatial.Quadtree

// isHardwareEraserHeld/isHardwareLassoHeld — состояние удержания кнопки, а не
// переключатели: сбрасываются при отпускании и не «залипают».
internal class StylusButtonManager(
    private val activeTool: () -> CanvasTool,
    private val onStateChanged: () -> Unit,
    private val viewportState: () -> ViewportState,
    private val quadtree: () -> Quadtree,
    private val airSelectDeleteEnabled: () -> Boolean,
    private val onAirEraseStrokes: (Set<Long>) -> Unit,
    private val clock: () -> Long = { SystemClock.uptimeMillis() }
) {
    var eraserScreenPos by mutableStateOf<Offset?>(null)
    var lassoScreenPos by mutableStateOf<Offset?>(null)
    var isHardwareEraserHeld by mutableStateOf(false)
        private set
    var isHardwareLassoHeld by mutableStateOf(false)
        private set

    private var wasStylusButtonPressed = false
    private var lastButtonPressTimeMs by mutableLongStateOf(0L)

    // Повторное нажатие кнопки в пределах 400 мс = лассо, одиночное = ластик.
    // Всегда возвращаем false: событие должно дойти до Compose-pointerInput.
    fun handlePointerInterop(motionEvent: MotionEvent): Boolean {
        val state = motionEvent.buttonState
        val pressed = (state and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
                (state and MotionEvent.BUTTON_SECONDARY) != 0

        if (pressed && !wasStylusButtonPressed) {
            val now = clock()
            if (now - lastButtonPressTimeMs <= 400L) {
                isHardwareLassoHeld = true
                isHardwareEraserHeld = false
            } else {
                isHardwareEraserHeld = true
                isHardwareLassoHeld = false
            }
            lastButtonPressTimeMs = now
        } else if (!pressed && wasStylusButtonPressed) {
            isHardwareEraserHeld = false
            isHardwareLassoHeld = false
        }
        wasStylusButtonPressed = pressed
        return false
    }

    // Hover приходит для стилуса без касания: превью ластика показываем при зажатой
    // кнопке или активном ластике, но подавляем в режиме лассо. Для лассо показываем
    // собственный кружок (пунктирный) при активном лассо или зажатой кнопке лассо.
    // При зажатой кнопке и включённой настройке — воздушное удаление штриха под курсором.
    suspend fun AwaitPointerEventScope.observeHover() {
        val airCandidates = ArrayList<Stroke>(8)
        val airHitIds = HashSet<Long>()

        while (true) {
            val event = awaitPointerEvent()
            val stylusChange = event.changes.firstOrNull {
                it.type == PointerType.Stylus || it.type == PointerType.Eraser
            }

            if (stylusChange == null || event.type == PointerEventType.Exit) {
                if (eraserScreenPos != null) {
                    eraserScreenPos = null
                }
                if (lassoScreenPos != null) {
                    lassoScreenPos = null
                }
            } else if (!stylusChange.pressed) {
                val showEraserPreview = !isHardwareLassoHeld && (
                        isHardwareEraserHeld ||
                                event.buttons.isSecondaryPressed ||
                                stylusChange.type == PointerType.Eraser ||
                                activeTool() == CanvasTool.ERASER
                        )

                if (showEraserPreview) {
                    if (eraserScreenPos != stylusChange.position) {
                        eraserScreenPos = stylusChange.position
                    }
                } else if (eraserScreenPos != null) {
                    eraserScreenPos = null
                }

                val showLassoPreview = isHardwareLassoHeld || activeTool() == CanvasTool.LASSO
                if (showLassoPreview) {
                    if (lassoScreenPos != stylusChange.position) {
                        lassoScreenPos = stylusChange.position
                    }
                } else if (lassoScreenPos != null) {
                    lassoScreenPos = null
                }

                // Воздушное удаление: только при зажатой кнопке пера.
                if (isHardwareEraserHeld && airSelectDeleteEnabled()) {
                    val vp = viewportState()
                    val worldX = vp.screenToWorldX(stylusChange.position.x)
                    val worldY = vp.screenToWorldY(stylusChange.position.y)
                    val worldRadius = AIR_HIT_RADIUS_PX / vp.scale.coerceAtLeast(0.15)
                    val hits = quadtree().findHitStrokeIds(
                        worldX = worldX,
                        worldY = worldY,
                        eraserRadius = worldRadius,
                        candidatesBuffer = airCandidates,
                        hitIdsBuffer = airHitIds
                    )
                    if (hits.isNotEmpty()) {
                        onAirEraseStrokes(hits)
                    }
                }
            }
        }
    }

    fun updateEraserPos(pos: Offset) {
        if (eraserScreenPos != pos) {
            eraserScreenPos = pos
        }
    }

    fun clearEraserPos() {
        if (eraserScreenPos != null) {
            eraserScreenPos = null
        }
    }

    fun updateLassoPos(pos: Offset) {
        if (lassoScreenPos != pos) {
            lassoScreenPos = pos
        }
    }

    fun clearLassoPos() {
        if (lassoScreenPos != null) {
            lassoScreenPos = null
        }
    }

    private companion object {
        // Радиус попадания при воздушном удалении (в экранных px) — маленький,
        // чтобы удалялся именно штрих под курсором, а не соседние.
        const val AIR_HIT_RADIUS_PX = 8.0
    }
}