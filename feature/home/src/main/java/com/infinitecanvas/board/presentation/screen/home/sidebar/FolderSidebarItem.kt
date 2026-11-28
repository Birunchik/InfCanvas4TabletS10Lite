package com.infinitecanvas.board.presentation.screen.home.sidebar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.Folder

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
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }

    val shape = RoundedCornerShape(28.dp)
    val background = when {
        isSelected -> MaterialTheme.colorScheme.secondaryContainer
        isSelectedForAction -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(background)
            .combinedClickable(
                onClick = {
                    // В режиме выделения клик переключает выделение, иначе открывает фильтр.
                    if (selectionMode) onToggleSelectionForAction() else onSelect()
                },
                onLongClick = onToggleSelectionForAction
            )
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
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
        Box {
            if (isSelectedForAction) {
                // Галочка вместо троеточия: папка сейчас в active-выделении.
                Icon(
                    imageVector = Icons.Default.Done,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(40.dp)
                        .padding(10.dp)
                )
            } else {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.action_folder_options),
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_rename)) },
                        onClick = {
                            menuOpen = false
                            onRequestRename()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.action_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onRequestDelete()
                        }
                    )
                }
            }
        }
    }
}
