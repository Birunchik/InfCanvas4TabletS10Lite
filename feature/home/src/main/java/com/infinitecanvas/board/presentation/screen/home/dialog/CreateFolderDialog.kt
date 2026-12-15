package com.infinitecanvas.board.presentation.screen.home.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.home.R

private val folderColors = listOf(
    null to R.string.folder_color_default,
    0xFFEF5350.toInt() to R.string.folder_color_red,
    0xFFFFA726.toInt() to R.string.folder_color_orange,
    0xFF66BB6A.toInt() to R.string.folder_color_green,
    0xFF42A5F5.toInt() to R.string.folder_color_blue,
    0xFFAB47BC.toInt() to R.string.folder_color_purple,
    0xFFEC407A.toInt() to R.string.folder_color_pink
)

@Composable
internal fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, Int?) -> Unit
) {
    var selectedColor by rememberSaveable { mutableStateOf<Int?>(null) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    TextInputDialog(
        title = stringResource(R.string.dialog_new_folder_title),
        confirmLabel = stringResource(R.string.action_create),
        isFolder = true,
        folderColor = selectedColor,
        onDismiss = onDismiss,
        onConfirm = { onConfirm(it, selectedColor) }
    ) {
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.dialog_folder_color_title),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for ((argb, label) in folderColors) {
                val selected = selectedColor == argb
                Box(
                    Modifier.size(48.dp).clip(shape)
                        .background(if (selected) colors.secondaryContainer else colors.surface)
                        .border(1.dp, if (selected) colors.onSurface else colors.outlineVariant, shape)
                        .selectable(selected, role = Role.RadioButton) { selectedColor = argb },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Folder, stringResource(label),
                        tint = argb?.let { Color(it) } ?: colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}
