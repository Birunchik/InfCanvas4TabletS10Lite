package com.infinitecanvas.board.presentation.screen.home.dialog

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.home.R
import com.infinitecanvas.board.domain.model.Folder

@Composable
internal fun TextInputDialog(
    title: String,
    initialValue: String = "",
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                // Проверяем trim, а не isNotEmpty: имя из одних пробелов не должно считаться валидным
                enabled = text.trim().isNotEmpty()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun MoveToFolderDialog(
    folders: List<Folder>,
    currentFolderId: Long?,
    onDismiss: () -> Unit,
    onSelectFolder: (Long?) -> Unit
) {
    // remember(currentFolderId): если диалог когда-нибудь начнут переиспользовать
    // для другой доски без пересоздания, выбор не «унаследуется» от предыдущей.
    var selectedId by remember(currentFolderId) { mutableStateOf(currentFolderId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_move_to_folder)) },
        text = {
            // heightIn обязателен: LazyColumn требует ограниченной высоты,
            // иначе ловит IllegalStateException на бесконечных constraints.
            // 320dp — компромисс: на телефоне помещается в диалог без переполнения,
            // на планшете всё ещё достаточно места для ~6-7 видимых строк.
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
            ) {
                // "Без папки" — фиксированный первый элемент, не из списка
                item(key = "unassigned") {
                    FolderRadioRow(
                        label = stringResource(R.string.folder_unassigned),
                        selected = selectedId == null,
                        onClick = { selectedId = null }
                    )
                }
                // state.folders уже отсортирован репозиторием (Шаг 3.3),
                // повторная сортировка здесь была бы дублированием.
                items(
                    items = folders,
                    key = { it.id }
                ) { folder ->
                    FolderRadioRow(
                        label = folder.name,
                        selected = selectedId == folder.id,
                        onClick = { selectedId = folder.id }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelectFolder(selectedId) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun FolderRadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label)
    }
}

@Composable
internal fun DeleteConfirmationDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.action_delete),
                    // Красный — единственный визуальный маркер, что действие разрушительное
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Диалог ввода поиска: иконка поиска в TopAppBar открывает его вместо
 * постоянного поля. Текст сразу идёт в onQueryChange (живой фильтр).
 */
@Composable
internal fun SearchDialog(
    initialQuery: String,
    onDismiss: () -> Unit,
    onQueryChange: (String) -> Unit
) {
    var query by remember { mutableStateOf(initialQuery) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_boards_hint)) },
        text = {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onQueryChange(it)
                },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.search_boards_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Диалог создания папки с выбором цвета иконки.
 * onConfirm(name, colorArgb): colorArgb = null означает «без цвета».
 */
@Composable
internal fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, Int?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_new_folder_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.dialog_folder_name_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.dialog_folder_color_title),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FolderColorDot(color = null, selected = selectedColor == null) {
                        selectedColor = null
                    }
                    FOLDER_COLOR_CHOICES.forEach { color ->
                        FolderColorDot(color = color, selected = selectedColor == color) {
                            selectedColor = color
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, selectedColor) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text(stringResource(R.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private val FOLDER_COLOR_CHOICES = listOf(
    0xFFEF5350.toInt(), // красный
    0xFFFFA726.toInt(), // оранжевый
    0xFF66BB6A.toInt(), // зелёный
    0xFF42A5F5.toInt(), // синий
    0xFFAB47BC.toInt(), // фиолетовый
    0xFFEC407A.toInt(), // розовый
)

@Composable
private fun FolderColorDot(
    color: Int?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val size = 32.dp
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (selected) {
                    Modifier.border(
                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        CircleShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (color == null) {
            Box(
                modifier = Modifier
                    .size(size - 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size - 8.dp)
                    .background(Color(color), CircleShape)
            )
        }
    }
}