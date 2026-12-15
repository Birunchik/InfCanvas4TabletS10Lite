package com.infinitecanvas.board.presentation.screen.home.card

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardSummary
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Карточка доски в гриде: тонкий координатор.
 * Превью и нижняя панель — отдельные composable'ы, карточка только связывает их.
 *
 * Долгое нажатие включает режим выделения (onToggleSelection). Пока режим
 * активен (selectionMode), одиночный клик тоже переключает выделение, а не
 * открывает доску. Выбранная карточка подсвечивается рамкой.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoardPreviewCard(
    board: BoardSummary,
    folderName: String?,
    isSelected: Boolean,
    selectionMode: Boolean,
    onOpenBoard: () -> Unit,
    onToggleSelection: () -> Unit,
    onLongPress: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestMove: () -> Unit,
    onRequestShare: () -> Unit,
    onRequestExport: () -> Unit,
    onRequestPin: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormatter = remember {
        SimpleDateFormat("d MMM yyyy", Locale.getDefault())
    }
    val formattedDate = remember(board.updatedAt, dateFormatter) {
        dateFormatter.format(Date(board.updatedAt))
    }

    val radius = 9.dp
    val shape = RoundedCornerShape(radius)
    val progress = remember(board.id) { Animatable(if (isSelected) 1f else 0f) }
    var held by remember(board.id) { mutableStateOf(false) }
    var stylusHover by remember(board.id) { mutableStateOf(false) }
    LaunchedEffect(board.id, isSelected) {
        val duration = when {
            !isSelected -> 120
            held -> 420
            else -> 170
        }
        held = false
        progress.animateLibraryTransition(isSelected, duration)
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .semantics { selected = isSelected }
            .drawWithContent {
                drawContent()
                if (stylusHover) drawRect(Color.Black.copy(alpha = 0.1f))
            }
            .pointerInput(board.id) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        stylusHover = (event.type == PointerEventType.Enter || event.type == PointerEventType.Move) &&
                            event.changes.any { it.type == PointerType.Stylus && !it.pressed }
                    }
                }
            }
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = { if (selectionMode) onToggleSelection() else onOpenBoard() },
                onLongClick = {
                    held = !isSelected
                    onLongPress()
                }
            )
            .padding(3.dp)
    ) {
        Box(
            Modifier.shadow(2.dp, shape)
                .selectionOutline(radius, progress.asState())
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
        ) {
            BoardThumbnail(board = board)
            if (isSelected) {
                Icon(
                    Icons.Default.Check, null,
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(26.dp)
                        .graphicsLayer {
                            val reveal = (progress.value * 3f).coerceAtMost(1f)
                            alpha = reveal
                            scaleX = 0.7f + 0.3f * reveal
                            scaleY = scaleX
                        }
                        .background(Color.Black, CircleShape).padding(4.dp),
                    tint = Color.White
                )
            }
        }
        BoardCardFooter(
            title = board.title,
            formattedDate = formattedDate,
            folderName = folderName,
            isPinned = board.isPinned,
            onRequestPin = onRequestPin,
            onRequestRename = onRequestRename,
            onRequestMove = onRequestMove,
            onRequestShare = onRequestShare,
            onRequestExport = onRequestExport,
            onRequestDelete = onRequestDelete
        )
    }
}
