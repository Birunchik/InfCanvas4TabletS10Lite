package com.infinitecanvas.board.presentation.screen.home

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal class LibraryAction(
    @StringRes val label: Int,
    val icon: ImageVector,
    val run: () -> Unit,
    val dividerBefore: Boolean = false
)

@Composable
internal fun LibraryOverflow(@StringRes description: Int, actions: () -> List<LibraryAction>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreHoriz, stringResource(description), tint = MaterialTheme.colorScheme.onSurface)
        }
        LibraryMenu(expanded, onDismiss = { expanded = false }) {
            actions().forEachIndexed { index, action ->
                if (index > 0 && action.dividerBefore) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                DropdownMenuItem(
                    text = { Text(stringResource(action.label), style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(action.icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    onClick = {
                        expanded = false
                        action.run()
                    }
                )
            }
        }
    }
}

@Composable
internal fun LibraryMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 200.dp),
        shape = RoundedCornerShape(12.dp),
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, colors.outlineVariant),
        content = content
    )
}
