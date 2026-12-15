package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.BoardGridSize
import com.infinitecanvas.board.domain.model.BoardSortOrder
import com.infinitecanvas.board.presentation.screen.home.LibraryMenu
import com.infinitecanvas.feature.home.R

@Composable
internal fun BoardSortMenu(sortOrder: BoardSortOrder, compact: Boolean, onSelect: (BoardSortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        BoardSortOrder.UPDATED_AT_DESC to R.string.sort_updated_desc,
        BoardSortOrder.UPDATED_AT_ASC to R.string.sort_updated_asc,
        BoardSortOrder.TITLE_ASC to R.string.sort_title_asc,
        BoardSortOrder.TITLE_DESC to R.string.sort_title_desc
    )
    Box {
        TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.action_sort), Modifier.size(20.dp))
            if (!compact) {
                Spacer(Modifier.width(6.dp))
                val byDate = sortOrder == BoardSortOrder.UPDATED_AT_DESC || sortOrder == BoardSortOrder.UPDATED_AT_ASC
                Text(stringResource(if (byDate) R.string.sort_date else R.string.sort_title))
                Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
            }
        }
        LibraryMenu(expanded, onDismiss = { expanded = false }) {
            for ((order, label) in options) {
                if (order == BoardSortOrder.TITLE_ASC) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                val asc = order == BoardSortOrder.TITLE_ASC || order == BoardSortOrder.UPDATED_AT_ASC
                ChoiceRow(stringResource(label), order == sortOrder, icon = {
                    Icon(if (asc) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, null, Modifier.size(20.dp))
                }) {
                    expanded = false
                    onSelect(order)
                }
            }
        }
    }
}

@Composable
internal fun BoardGridMenu(grid: BoardGridSize, onSelect: (BoardGridSize) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Outlined.GridView, stringResource(R.string.action_board_grid), Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(grid.columns.toString())
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
        }
        LibraryMenu(expanded, onDismiss = { expanded = false }) {
            for (option in BoardGridSize.entries) {
                ChoiceRow(stringResource(R.string.boards_in_row, option.columns), option == grid, icon = {
                    Row(Modifier.size(22.dp, 16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(option.columns) {
                            Spacer(Modifier.weight(1f).fillMaxHeight().background(
                                MaterialTheme.colorScheme.onSurface, RoundedCornerShape(1.dp)
                            ))
                        }
                    }
                }) {
                    expanded = false
                    onSelect(option)
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, active: Boolean, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenuItem(
        modifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.secondaryContainer else colors.surface)
            .semantics { selected = active },
        text = {
            Text(label, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        },
        leadingIcon = icon,
        trailingIcon = { if (active) Icon(Icons.Default.Check, null, Modifier.size(18.dp)) },
        contentPadding = PaddingValues(horizontal = 12.dp),
        onClick = onClick
    )
}
