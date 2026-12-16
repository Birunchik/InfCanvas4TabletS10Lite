package com.infinitecanvas.board.presentation.screen.home.pane

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infinitecanvas.feature.home.R

@Composable
internal fun BoardsTopBar(
    title: String,
    selectionBar: (@Composable () -> Unit)?,
    onOpenDrawer: (() -> Unit)?,
    search: TextFieldState,
    onRequestImport: () -> Unit,
    onCreateBoard: () -> Unit
) {
    var searching by rememberSaveable { mutableStateOf(false) }
    val query = search.text
    BoxWithConstraints(
        // Редактор скрывает системные панели до конца перехода. Сохраняем место для них.
        Modifier.fillMaxWidth().windowInsetsPadding(
            WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
                .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        )
    ) {
        val wide = maxWidth >= 640.dp
        val searchWidth = (maxWidth * 0.32f).coerceAtMost(360.dp)
        val expanded = !wide && (searching || query.isNotEmpty())
        val focus = LocalFocusManager.current
        fun closeSearch() {
            searching = false
            search.clearText()
            focus.clearFocus()
        }
        BackHandler(enabled = expanded && selectionBar == null) { closeSearch() }
        Row(
            Modifier.fillMaxWidth().height(if (wide) 80.dp else 64.dp)
                .padding(horizontal = if (wide) 20.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onOpenDrawer != null) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, stringResource(R.string.action_open_folders))
                }
            }
            SelectionHeader(selectionBar, Modifier.weight(1f).fillMaxHeight()) {
                if (!expanded) {
                    SectionTransition(title, title, 12.dp, Modifier.weight(1f).padding(start = 4.dp)) { label ->
                        Text(
                            label, fontWeight = FontWeight.Bold, fontSize = if (wide) 38.sp else 22.sp,
                            letterSpacing = (-0.8).sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (wide || expanded) {
                    val requester = remember { FocusRequester() }
                    val shape = RoundedCornerShape(8.dp)
                    val width = if (wide) Modifier.width(searchWidth) else Modifier.weight(1f)
                    Row(
                        width.height(44.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, null, Modifier.size(20.dp))
                        BasicTextField(
                            state = search,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).focusRequester(requester),
                            lineLimits = TextFieldLineLimits.SingleLine,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            onKeyboardAction = { focus.clearFocus() },
                            decorator = { input ->
                                Box {
                                    if (query.isEmpty()) Text(
                                        stringResource(R.string.search_boards_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    input()
                                }
                            }
                        )
                        if (expanded || query.isNotEmpty()) {
                            IconButton(onClick = { closeSearch() }) {
                                Icon(Icons.Default.Close, stringResource(R.string.action_clear_search))
                            }
                        }
                    }
                    LaunchedEffect(expanded) { if (expanded && searching) requester.requestFocus() }
                } else {
                    IconButton(onClick = { searching = true }) {
                        Icon(Icons.Default.Search, stringResource(R.string.search_boards_hint))
                    }
                }
                if (!expanded) {
                    IconButton(onClick = onRequestImport, modifier = Modifier.width(if (wide) 68.dp else 48.dp)) {
                        Icon(Icons.Outlined.FileDownload, stringResource(R.string.action_import_board))
                    }
                    Button(
                        onClick = onCreateBoard, shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(48.dp).widthIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = if (wide) 18.dp else 10.dp)
                    ) {
                        val label = stringResource(R.string.action_new_board)
                        Icon(Icons.Default.Add, if (wide) null else label)
                        if (wide) {
                            Spacer(Modifier.width(8.dp))
                            Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
