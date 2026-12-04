package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.BoardSortOrder

/**
 * Верхняя панель экрана досок: заголовок фильтра и три иконки справа —
 * поиск (открывает отдельный ввод), сортировка, настройки.
 *
 * Расположение задано требованием: иконка сортировки слева от поиска,
 * иконка настроек — справа от поиска. Порядок по убыванию близости к заголовку:
 * [настройки] [импорт] [поиск] [сортировка] | заголовок (слева), меню папок — слева.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoardsTopBar(
    title: String,
    sortOrder: BoardSortOrder,
    onOpenDrawer: (() -> Unit)?,
    onRequestSearch: () -> Unit,
    onRequestImport: () -> Unit,
    onSelectSortOrder: (BoardSortOrder) -> Unit,
    onRequestSettings: () -> Unit
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    TopAppBar(
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                // Порядок по требованию: сортировка слева от поиска, настройки справа.
                // Итоговое расположение слева направо: [сортировка] [поиск] [настройки].
                Box {
                    IconButton(
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = stringResource(R.string.action_sort)
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        SortMenuItem(
                            label = stringResource(R.string.sort_updated_desc),
                            selected = sortOrder == BoardSortOrder.UPDATED_AT_DESC,
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOrder(BoardSortOrder.UPDATED_AT_DESC)
                            }
                        )
                        SortMenuItem(
                            label = stringResource(R.string.sort_updated_asc),
                            selected = sortOrder == BoardSortOrder.UPDATED_AT_ASC,
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOrder(BoardSortOrder.UPDATED_AT_ASC)
                            }
                        )
                        SortMenuItem(
                            label = stringResource(R.string.sort_title_asc),
                            selected = sortOrder == BoardSortOrder.TITLE_ASC,
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOrder(BoardSortOrder.TITLE_ASC)
                            }
                        )
                        SortMenuItem(
                            label = stringResource(R.string.sort_title_desc),
                            selected = sortOrder == BoardSortOrder.TITLE_DESC,
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOrder(BoardSortOrder.TITLE_DESC)
                            }
                        )
                    }
                }
                // Поиск — иконка вместо поля; открывает отдельный ввод.
                IconButton(
                    onClick = onRequestSearch,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.search_boards_hint)
                    )
                }
                // Импорт доски из файла — правее поиска.
                IconButton(
                    onClick = onRequestImport,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.UploadFile,
                        contentDescription = stringResource(R.string.action_import_board)
                    )
                }
                // Настройки — правее импорта.
                IconButton(
                    onClick = onRequestSettings,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = stringResource(R.string.action_settings)
                    )
                }
            }
        },
        navigationIcon = {
            if (onOpenDrawer != null) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.action_open_folders)
                    )
                }
            }
        }
    )
}

@Composable
private fun SortMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null)
            }
        },
        onClick = onClick
    )
}
