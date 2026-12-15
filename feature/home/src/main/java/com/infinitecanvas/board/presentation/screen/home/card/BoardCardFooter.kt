package com.infinitecanvas.board.presentation.screen.home.card

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infinitecanvas.board.presentation.screen.home.LibraryAction
import com.infinitecanvas.board.presentation.screen.home.LibraryOverflow
import com.infinitecanvas.feature.home.R

/**
 * Нижняя панель карточки доски: заголовок, «дата • папка», overflow-меню.
 *
 * formattedDate приходит снаружи, а не формируется здесь: locale/формат —
 * ответственность BoardPreviewCard, footer не должен знать про SimpleDateFormat.
 */
@Composable
internal fun BoardCardFooter(
    title: String,
    formattedDate: String,
    folderName: String?,
    isPinned: Boolean,
    onRequestRename: () -> Unit,
    onRequestMove: () -> Unit,
    onRequestShare: () -> Unit,
    onRequestExport: () -> Unit,
    onRequestPin: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 4.dp)) {
        val narrow = maxWidth < 144.dp
        Column(
            modifier = Modifier.fillMaxWidth().then(
                if (narrow) Modifier.padding(bottom = 48.dp)
                else Modifier.padding(start = 4.dp, end = 48.dp)
            ),
            horizontalAlignment = if (narrow) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = if (narrow) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!narrow) {
                val subtitle = if (folderName != null) {
                    "$formattedDate • $folderName"
                } else {
                    formattedDate
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(Modifier.align(if (narrow) Alignment.BottomCenter else Alignment.CenterEnd)) {
            val pinIcon = if (isPinned) ImageVector.vectorResource(R.drawable.pin_off) else Icons.Outlined.PushPin
            LibraryOverflow(R.string.action_board_options) {
                listOf(
                    LibraryAction(R.string.action_rename, Icons.Outlined.Edit, onRequestRename),
                    LibraryAction(R.string.action_move_to_folder, Icons.AutoMirrored.Outlined.DriveFileMove, onRequestMove),
                    LibraryAction(
                        if (isPinned) R.string.action_unpin_board else R.string.action_pin_board,
                        pinIcon, onRequestPin
                    ),
                    LibraryAction(R.string.action_share_board, Icons.Outlined.Share, onRequestShare, dividerBefore = true),
                    LibraryAction(R.string.action_export_board, Icons.Outlined.FileDownload, onRequestExport),
                    LibraryAction(R.string.action_delete, Icons.Outlined.Delete, onRequestDelete, dividerBefore = true)
                )
            }
        }
    }
}
