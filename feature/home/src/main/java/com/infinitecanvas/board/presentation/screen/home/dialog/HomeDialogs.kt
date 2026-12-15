package com.infinitecanvas.board.presentation.screen.home.dialog

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.feature.home.R

private val controlShape = RoundedCornerShape(8.dp)

@Composable
private fun LibraryDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean = true,
    deleting: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 432.dp).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(20.dp))
                content()
                HorizontalDivider(Modifier.padding(vertical = 20.dp))
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss, shape = controlShape) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Button(onClick = onConfirm, enabled = enabled, shape = controlShape) {
                        if (deleting) {
                            Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(confirmLabel)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TextInputDialog(
    title: String,
    initialValue: String = "",
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    isFolder: Boolean = false,
    folderColor: Int? = null,
    extraContent: @Composable () -> Unit = {}
) {
    val name = rememberTextFieldState(initialValue)
    val colors = MaterialTheme.colorScheme
    fun confirm() {
        val value = name.text.toString().trim()
        if (value.isNotEmpty()) onConfirm(value)
    }

    LibraryDialog(title, confirmLabel, onDismiss, ::confirm, enabled = name.text.isNotBlank()) {
        OutlinedTextField(
            state = name,
            modifier = Modifier.fillMaxWidth(),
            shape = controlShape,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { confirm() },
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = colors.outlineVariant,
                unfocusedContainerColor = colors.surfaceContainerLow
            ),
            leadingIcon = {
                Icon(
                    if (isFolder) Icons.Outlined.Folder else Icons.Outlined.Layers,
                    null, tint = folderColor?.let { Color(it) } ?: colors.onSurfaceVariant
                )
            },
            placeholder = {
                Text(stringResource(if (isFolder) R.string.dialog_folder_name_hint else R.string.dialog_board_name_hint))
            }
        )
        extraContent()
    }
}

@Composable
internal fun MoveToFolderDialog(
    folders: List<Folder>,
    currentFolderId: Long?,
    onDismiss: () -> Unit,
    multiple: Boolean = false,
    onSelectFolder: (Long?) -> Unit
) {
    var selectedId by rememberSaveable(currentFolderId) { mutableStateOf(currentFolderId) }
    LibraryDialog(
        title = stringResource(if (multiple) R.string.dialog_move_selected_title else R.string.action_move_to_folder),
        confirmLabel = stringResource(R.string.action_move_selected),
        onDismiss = onDismiss,
        enabled = selectedId == null || folders.any { it.id == selectedId },
        onConfirm = { onSelectFolder(selectedId) }
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).selectableGroup()) {
            item(key = "unassigned") {
                DestinationRow(null, selectedId == null) { selectedId = null }
            }
            items(folders, key = { it.id }) { folder ->
                DestinationRow(folder, selectedId == folder.id) { selectedId = folder.id }
            }
        }
    }
}

@Composable
private fun DestinationRow(folder: Folder?, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(controlShape)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            if (folder == null) Icons.Outlined.Inbox else Icons.Outlined.Folder,
            null, tint = folder?.colorArgb?.let { Color(it) } ?: colors.onSurfaceVariant
        )
        Text(
            folder?.name ?: stringResource(R.string.folder_unassigned),
            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
        if (selected) Icon(Icons.Default.Check, null, Modifier.size(20.dp))
    }
}

@Composable
internal fun DeleteConfirmationDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    LibraryDialog(title, stringResource(R.string.action_delete), onDismiss, onConfirm, deleting = true) {
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
