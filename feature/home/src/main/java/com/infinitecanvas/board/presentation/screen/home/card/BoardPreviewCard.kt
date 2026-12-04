package com.infinitecanvas.board.presentation.screen.home.card

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardSummary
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
    onRequestRename: () -> Unit,
    onRequestMove: () -> Unit,
    onRequestShare: () -> Unit,
    onRequestExport: () -> Unit,
    onRequestPin: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormatter = remember {
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
    }
    val formattedDate = remember(board.updatedAt, dateFormatter) {
        dateFormatter.format(Date(board.updatedAt))
    }

    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                // В режиме выделения клик переключает выделение, иначе открывает.
                onClick = { if (selectionMode) onToggleSelection() else onOpenBoard() },
                onLongClick = onToggleSelection
            ),
        shape = RoundedCornerShape(16.dp),
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column {
            BoardThumbnail(board = board)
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
}
