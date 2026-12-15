package com.infinitecanvas.board.presentation.screen.home.sidebar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.presentation.screen.home.LibraryAction
import com.infinitecanvas.board.presentation.screen.home.LibraryOverflow
import com.infinitecanvas.feature.home.R

/**
 * Один элемент списка папок в sidebar: иконка + имя + overflow-меню.
 *
 * Собран вручную (Row + combinedClickable), а не поверх [androidx.compose.material3.NavigationDrawerItem]:
 * у последнего свой clickable распознаватель, который конфликтовал с долгим
 * нажатием (после long-press отпускание всё равно вызывало onClick и схлопывало
 * режим выделения). Единый [combinedClickable] гарантирует: tap и long-press
 * взаимоисключающие.
 *
 * isSelected — выбор фильтра (папка открыта как фильтр), даёт подсветку фона.
 * isSelectedForAction — папка в active-выделении мультивыбора, меняет троеточие на галочку.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderSidebarItem(
    folder: Folder,
    isSelected: Boolean,
    isSelectedForAction: Boolean,
    selectionMode: Boolean,
    onSelect: () -> Unit,
    onToggleSelectionForAction: () -> Unit,
    onLongPress: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .sectionBackground(isSelected, isSelectedForAction)
            .combinedClickable(
                onClick = {
                    // В режиме выделения клик переключает выделение, иначе открывает фильтр.
                    if (selectionMode) onToggleSelectionForAction() else onSelect()
                },
                onLongClick = onLongPress
            )
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Folder,
            contentDescription = null,
            tint = folder.colorArgb?.let { Color(it) }
                ?: MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = folder.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (isSelectedForAction) {
            Icon(
                imageVector = Icons.Default.Done,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp).padding(13.dp)
            )
        } else {
            LibraryOverflow(R.string.action_folder_options) {
                listOf(
                    LibraryAction(R.string.action_rename, Icons.Outlined.Edit, onRequestRename),
                    LibraryAction(R.string.action_delete, Icons.Outlined.Delete, onRequestDelete, dividerBefore = true)
                )
            }
        }
    }
}
