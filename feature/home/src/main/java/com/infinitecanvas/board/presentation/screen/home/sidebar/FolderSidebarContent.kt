package com.infinitecanvas.board.presentation.screen.home.sidebar

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import com.infinitecanvas.board.presentation.screen.home.pane.inactiveDuringExit
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.presentation.screen.home.DragSelection
import com.infinitecanvas.board.presentation.screen.home.FolderFilter
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition
import com.infinitecanvas.board.presentation.screen.home.dragSelection
import com.infinitecanvas.board.presentation.screen.home.pane.SelectionBar
import com.infinitecanvas.board.presentation.screen.home.pane.SelectionHeader
import com.infinitecanvas.feature.home.R

@Composable
internal fun FolderSidebarContent(
    folders: List<Folder>,
    selectedFilter: FolderFilter,
    selectedFolderIds: Set<Long>,
    onSelectFilter: (FolderFilter) -> Unit,
    onToggleFolderSelection: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onRequestSettings: () -> Unit,
    onRequestCreateFolder: () -> Unit,
    onRequestDeleteSelectedFolders: () -> Unit,
    onRequestRenameFolder: (Folder) -> Unit,
    onRequestDeleteFolder: (Folder) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(280.dp)
            .fillMaxHeight()
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        SelectionHeader(
            selectionBar = if (selectedFolderIds.isEmpty()) null else ({
                SelectionBar(selectedFolderIds.size, onClearSelection, onRequestDeleteSelectedFolders)
            }),
            modifier = Modifier.fillMaxWidth().height(64.dp)
        ) {
            Spacer(Modifier.width(10.dp))
            Icon(painterResource(R.drawable.library_mark), null, Modifier.width(42.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                stringResource(R.string.library_brand), fontSize = 25.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 1
            )
        }
        Spacer(Modifier.height(12.dp))
        SidebarRow(Icons.Outlined.Layers, stringResource(R.string.folder_all_boards), selectedFilter is FolderFilter.All) {
            onSelectFilter(FolderFilter.All)
        }
        SidebarRow(Icons.Outlined.Inbox, stringResource(R.string.folder_unassigned), selectedFilter is FolderFilter.Unassigned) {
            onSelectFilter(FolderFilter.Unassigned)
        }
        HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 14.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.folders_section_title).uppercase(),
                style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRequestCreateFolder) {
                Icon(Icons.Default.Add, stringResource(R.string.action_create_folder))
            }
        }

        val list = rememberLazyListState()
        val motion = rememberFolderListMotion(list, folders, (selectedFilter as? FolderFilter.Custom)?.folderId)
        val drag = remember(folders) { DragSelection() }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            motion.DepartingFolders { folder, position ->
                FolderSidebarItem(
                    folder = folder, modifier = position.inactiveDuringExit(true),
                    isSelected = false, isSelectedForAction = false, selectionMode = false,
                    onLongPress = {}, onSelect = {}, onToggleSelectionForAction = {},
                    onRequestRename = {}, onRequestDelete = {}
                )
            }
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().dragSelection(drag, list) { position ->
                    list.layoutInfo.visibleItemsInfo.firstOrNull {
                        position.y >= it.offset && position.y < it.offset + it.size
                    }?.index
                },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(
                    items = folders,
                    key = { _, folder -> folder.id },
                    contentType = { _, _ -> "folder_item" }
                ) { index, folder ->
                    val isSelected = selectedFilter is FolderFilter.Custom &&
                            selectedFilter.folderId == folder.id
                    FolderSidebarItem(
                        modifier = motion.item(folder.id),
                        folder = folder,
                        isSelected = isSelected,
                        isSelectedForAction = folder.id in selectedFolderIds,
                        selectionMode = selectedFolderIds.isNotEmpty(),
                        onLongPress = {
                            drag.start(index) { onToggleFolderSelection(folders[it].id) }
                        },
                        onSelect = { onSelectFilter(FolderFilter.Custom(folder.id, folder.name)) },
                        onToggleSelectionForAction = { onToggleFolderSelection(folder.id) },
                        onRequestRename = { onRequestRenameFolder(folder) },
                        onRequestDelete = { onRequestDeleteFolder(folder) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        SidebarRow(Icons.Outlined.Settings, stringResource(R.string.action_settings), false, onRequestSettings)
    }
}

@Composable
private fun SidebarRow(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .sectionBackground(active)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
internal fun Modifier.sectionBackground(active: Boolean, selectedForAction: Boolean = false): Modifier {
    val highlight = remember { Animatable(if (active) 1f else 0f) }
    LaunchedEffect(active) { highlight.animateLibraryTransition(active, 240) }
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        if (selectedForAction) drawRect(colors.primaryContainer)
        if (highlight.value > 0f) drawRect(colors.secondaryContainer, alpha = highlight.value)
    }
}
