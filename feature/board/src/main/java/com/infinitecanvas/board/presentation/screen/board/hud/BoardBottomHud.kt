package com.infinitecanvas.board.presentation.screen.board.hud

import com.infinitecanvas.board.presentation.screen.board.traceBoardComposition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.infinitecanvas.board.domain.model.ViewportState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.infinitecanvas.feature.board.R
import kotlin.math.roundToInt

@Composable
// Состав кнопок зависит от выделения и crop-режима. Кнопка «снять выделение» (крестик)
// удалена по требованию 3.2 — выделение снимается касанием пустого места на холсте.
internal fun BoardBottomHud(
    viewport: State<ViewportState>,
    isZoomLocked: Boolean,
    selectedCount: Int,
    hasSelectedImage: Boolean,
    hasClipboardContent: Boolean,
    isSelectedImagePinned: Boolean,
    cropMode: Boolean,
    onTogglePinSelectedImage: () -> Unit,
    onToggleZoomLock: () -> Unit,
    onResetZoom: () -> Unit,
    onCopySelected: () -> Unit,
    onPasteClipboard: () -> Unit,
    onDeleteSelected: () -> Unit,
    onDeleteSelectedImage: () -> Unit,
    onEnterCropMode: () -> Unit,
    onApplyCrop: () -> Unit,
    onCancelCrop: () -> Unit,
    modifier: Modifier = Modifier
) {
    traceBoardComposition("IC_uiHud")
    BoardPanelSurface(BoardPanel.Floating, modifier) {
        FlowRow(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (cropMode || selectedCount > 0 || hasSelectedImage || hasClipboardContent) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (cropMode) {
                        // Подтвердить обрезку.
                        IconButton(
                            onClick = onApplyCrop,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(R.string.action_apply_crop),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        // Отменить обрезку.
                        IconButton(
                            onClick = onCancelCrop,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_cancel_crop)
                            )
                        }
                    } else {
                        if (selectedCount > 0) {
                            IconButton(
                                onClick = onCopySelected,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy_selected),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            IconButton(
                                onClick = onDeleteSelected,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.action_delete_selected),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        if (hasSelectedImage) {
                            IconToggleButton(
                                checked = isSelectedImagePinned,
                                onCheckedChange = { onTogglePinSelectedImage() },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelectedImagePinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = stringResource(
                                        if (isSelectedImagePinned) R.string.action_unpin_image else R.string.action_pin_image
                                    ),
                                    tint = if (isSelectedImagePinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = onDeleteSelectedImage,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.action_delete_image),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }

                            // Вход в режим обрезки (3.1).
                            IconButton(
                                onClick = onEnterCropMode,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Crop,
                                    contentDescription = stringResource(R.string.action_crop_image),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        if (hasClipboardContent) {
                            IconButton(
                                onClick = onPasteClipboard,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste_clipboard),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconToggleButton(
                    checked = isZoomLocked,
                    onCheckedChange = { onToggleZoomLock() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isZoomLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = stringResource(
                            if (isZoomLocked) R.string.zoom_locked else R.string.zoom_unlocked
                        ),
                        tint = if (isZoomLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                FilledTonalButton(
                    onClick = onResetZoom,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                ) {
                    val zoomPercent by remember(viewport) {
                        derivedStateOf { (viewport.value.scale * 100).roundToInt() }
                    }
                    traceBoardComposition("IC_uiPercent")
                    Text(
                        text = "$zoomPercent%",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
