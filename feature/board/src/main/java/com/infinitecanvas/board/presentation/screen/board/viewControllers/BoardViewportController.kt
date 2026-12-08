package com.infinitecanvas.board.presentation.screen.board.viewControllers

import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.WorldBounds
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Верхняя граница зума — общая для жеста и любых программных изменений масштаба.
private const val MAX_SCALE = 4.0

// Нижняя граница, когда на доске ещё нет содержимого: вписывать нечего,
// поэтому оставляем прежние 15 %.
private const val MIN_SCALE_WITHOUT_CONTENT = 0.15

// Доля экрана, которую содержимое занимает на минимальном масштабе: по 5 % отступа
// с каждой стороны, чтобы фигура не упиралась в края экрана вплотную.
private const val FIT_FRACTION = 0.9

// Защита от деления на ноль для вырожденной фигуры (точка, линия).
private const val MIN_CONTENT_EXTENT = 1.0

// Числовая страховка от «нулевого» масштаба на патологически огромной доске.
private const val MIN_SCALE = 1e-4

// Размер canvas живёт здесь, а не в ViewportState: он не сохраняется в доску,
// но нужен конвертациям screen↔world для pinned-картинок.
internal class BoardViewportController(
    private val onViewportChanged: () -> Unit,
    // Границы всего содержимого доски в world-координатах. Pinned-картинки сюда
    // не входят: их bounds заданы в экранных px и от масштаба не зависят.
    // Провайдер вызывается на каждой трансформации, поэтому обязан быть дешёвым —
    // объединение штрихов кэширует BoardStrokeController.
    private val contentBounds: () -> WorldBounds? = { null }
) {
    var canvasWidthPx: Int = 1280
        private set
    var canvasHeightPx: Int = 800
        private set

    // Верх canvas перекрыт шапкой и панелью инструментов: эти пиксели не видны,
    // поэтому вписывание содержимого считается только по оставшейся части экрана.
    private var visibleTopPx: Int = 0

    private val _viewportState = MutableStateFlow(ViewportState())
    val viewportState: StateFlow<ViewportState> = _viewportState.asStateFlow()

    private val _isZoomLocked = MutableStateFlow(false)
    val isZoomLocked: StateFlow<Boolean> = _isZoomLocked.asStateFlow()

    // Сохранённый viewport мог быть записан старой версией с бо́льшим максимумом:
    // верхнюю границу применяем сразу при открытии. Нижнюю здесь не трогаем — она
    // зависит от размера canvas и содержимого, которые на момент загрузки могут быть
    // ещё не готовы; первый жест выровняет масштаб по динамическому минимуму.
    fun setViewport(state: ViewportState) {
        _viewportState.value = state.copy(scale = state.scale.coerceAtMost(MAX_SCALE))
    }

    // Нулевые размеры игнорируем: Compose присылает 0 на первом layout или при
    // сворачивании, а делить на такой размер в конвертациях нельзя.
    fun updateCanvasSize(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            canvasWidthPx = widthPx
            canvasHeightPx = heightPx
        }
    }

    /**
     * Высота верхней непрозрачной панели (шапка + тулбар) в пикселях canvas.
     * Приходит из layout и влияет только на расчёт минимального зума: на этом
     * масштабе содержимое должно помещаться в реально видимую область.
     */
    fun updateVisibleTop(topPx: Int) {
        if (topPx >= 0) visibleTopPx = topPx
    }

    // Центроид — точка, которая остаётся под пальцами: offset пересчитывается
    // относительно неё, поэтому зум не «уезжает» в угол экрана.
    fun onTransform(
        panX: Float,
        panY: Float,
        zoom: Float,
        centroidX: Float,
        centroidY: Float
    ) {
        _viewportState.update { state ->
            // Lock отключает только масштаб: pan применяется всегда, иначе при заблокированном
            // зуме доску нельзя было бы двигать.
            val effectiveZoom = if (_isZoomLocked.value) 1.0 else zoom.toDouble()
            // Нижняя граница динамическая (см. minScaleForContent), верхняя — 400 %.
            val minScale = minScaleForContent()
            val rawScale = state.scale * effectiveZoom
            // Сохранённый до апдейта или «уменьшенный» при добавлении штрихов вид может
            // оказаться ниже нового минимума. Принудительно подтягивать его нельзя —
            // вид дёргался бы при обычном пане. Просто не даём отдаляться ещё сильнее,
            // а как только пользователь приблизится выше минимума, работает обычный кламп.
            val newScale = if (state.scale < minScale) {
                max(rawScale, state.scale).coerceAtMost(MAX_SCALE)
            } else {
                rawScale.coerceIn(minScale, MAX_SCALE)
            }
            // Делим на state.scale, а не берём zoom: на границах клампа фактический масштаб
            // меньше жеста, и offset должен следовать за фактическим, иначе картинка «поплывёт».
            val actualZoom = newScale / state.scale

            val newOffsetX = centroidX - (centroidX - state.offsetX) * actualZoom + panX
            val newOffsetY = centroidY - (centroidY - state.offsetY) * actualZoom + panY

            state.copy(
                offsetX = newOffsetX,
                offsetY = newOffsetY,
                scale = newScale
            )
        }
        onViewportChanged()
    }

    /**
     * Минимальный масштаб, при котором всё содержимое доски целиком помещается
     * в ВИДИМУЮ часть экрана (с отступом [FIT_FRACTION]). Верх экрана занимают
     * шапка и тулбар, поэтому их высота вычитается из доступной высоты.
     * Меньше этого зум не опускается.
     *
     * Выше 100 % граница не поднимается: для маленькой доски «вписать» требовало бы
     * увеличивать масштаб, а это уже не «минимальный зум», а невозможность отдалиться.
     */
    internal fun minScaleForContent(): Double {
        val bounds = contentBounds() ?: return MIN_SCALE_WITHOUT_CONTENT
        val visibleHeight = (canvasHeightPx - visibleTopPx).coerceAtLeast(1)
        val availableWidth = canvasWidthPx * FIT_FRACTION
        val availableHeight = visibleHeight * FIT_FRACTION
        if (availableWidth <= 0.0 || availableHeight <= 0.0) return MIN_SCALE_WITHOUT_CONTENT

        val fitScale = min(
            availableWidth / bounds.width.coerceAtLeast(MIN_CONTENT_EXTENT),
            availableHeight / bounds.height.coerceAtLeast(MIN_CONTENT_EXTENT)
        )
        return fitScale.coerceIn(MIN_SCALE, 1.0)
    }

    fun toggleZoomLock() {
        _isZoomLocked.update { !it }
    }

    // Кнопка зума сбрасывает масштаб к 100 %, но НЕ к координатам (0,0): центр текущего
    // вида остаётся под центром экрана, то есть камера «приближается к месту, где сейчас».
    // Это намеренно не подчиняется динамическому минимуму: сброс всегда даёт 100 %.
    fun fitToCurrentCenter() {
        val state = _viewportState.value
        val centerWorldX = state.screenToWorldX(canvasWidthPx * 0.5f)
        val centerWorldY = state.screenToWorldY(canvasHeightPx * 0.5f)
        _viewportState.value = ViewportState(
            offsetX = canvasWidthPx * 0.5 - centerWorldX,
            offsetY = canvasHeightPx * 0.5 - centerWorldY,
            scale = 1.0
        )
        onViewportChanged()
    }
}
