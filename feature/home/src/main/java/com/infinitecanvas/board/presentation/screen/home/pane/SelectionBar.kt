package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.presentation.screen.home.LibraryAction
import com.infinitecanvas.board.presentation.screen.home.LibraryOverflow
import com.infinitecanvas.feature.home.R

internal class BoardActions(
    val share: () -> Unit,
    val export: () -> Unit,
    val move: () -> Unit,
    val pin: (() -> Unit)?,
    val transferring: Boolean,
    val unpin: (() -> Unit)? = null
)

@Composable
internal fun SelectionBar(
    count: Int,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    boards: BoardActions? = null
) {
    val delete = LibraryAction(R.string.action_delete_selected, Icons.Outlined.Delete, onDelete, dividerBefore = true)
    val actions = buildList {
        if (boards != null && !boards.transferring) {
            add(LibraryAction(R.string.action_share_board, Icons.Outlined.Share, boards.share))
            add(LibraryAction(R.string.action_export_board, Icons.Outlined.FileDownload, boards.export))
            add(LibraryAction(R.string.action_move_selected, Icons.AutoMirrored.Outlined.DriveFileMove, boards.move))
            if (boards.pin != null) {
                add(LibraryAction(R.string.action_pin_selected, Icons.Outlined.PushPin, boards.pin))
            }
            if (boards.unpin != null) {
                add(LibraryAction(R.string.action_unpin_selected, ImageVector.vectorResource(R.drawable.pin_off), boards.unpin))
            }
        }
        if (boards?.transferring != true) add(delete)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Учитываем реальную ширину панели после вычета бокового меню и отступов.
        val compact = boards != null && maxWidth < 432.dp
        val countWidth = if (compact) 48.dp else 144.dp
        val slots = ((maxWidth - 48.dp - countWidth) / 48.dp).toInt().coerceAtLeast(1)
        val visible = if (actions.size <= slots) actions.size else slots - 1
        val normal = MaterialTheme.colorScheme.onSurface
        val error = MaterialTheme.colorScheme.error
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, stringResource(R.string.action_clear_selection))
            }
            Text(
                text = if (compact) count.toString()
                    else stringResource(R.string.selected_count_label, count),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (boards?.transferring == true) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            for (action in actions.take(visible)) {
                IconButton(onClick = action.run) {
                    Icon(action.icon, stringResource(action.label), tint = if (action == delete) error else normal)
                }
            }
            if (visible < actions.size) {
                LibraryOverflow(R.string.selection_more) { actions.drop(visible) }
            }
        }
    }
}
