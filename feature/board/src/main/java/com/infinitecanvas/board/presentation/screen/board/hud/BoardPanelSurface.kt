package com.infinitecanvas.board.presentation.screen.board.hud

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.presentation.theme.ui.LibraryTheme

internal enum class BoardPanel { Header, Tools, Floating }

@Composable
internal fun BoardPanelSurface(
    panel: BoardPanel,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    LibraryTheme {
        val colors = MaterialTheme.colorScheme
        val floating = panel == BoardPanel.Floating
        Surface(
            modifier = modifier,
            shape = if (floating) RoundedCornerShape(12.dp) else RectangleShape,
            color = if (panel == BoardPanel.Tools) colors.surfaceContainerLow else colors.surface,
            contentColor = colors.onSurface,
            border = if (floating) BorderStroke(1.dp, colors.outlineVariant) else null,
            shadowElevation = if (floating) 2.dp else 0.dp,
            content = content
        )
    }
}

@Composable
internal fun BoardDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.width(300.dp),
        shape = RoundedCornerShape(12.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        content = content
    )
}
