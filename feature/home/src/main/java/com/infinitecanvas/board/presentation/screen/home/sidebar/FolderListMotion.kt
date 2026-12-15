package com.infinitecanvas.board.presentation.screen.home.sidebar

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.infinitecanvas.board.domain.model.Folder
import com.infinitecanvas.board.presentation.screen.home.animateLibraryTransition
import com.infinitecanvas.board.presentation.screen.home.withLibraryMotion

private class FolderHistory {
    var last: FolderListMotion? = null
    var folders: List<Folder> = emptyList()
}

@Composable
internal fun rememberFolderListMotion(
    list: LazyListState,
    folders: List<Folder>,
    selectedId: Long?
): FolderListMotion {
    val history = remember(list) { FolderHistory() }
    val ids = remember(folders) { folders.map { it.id } }
    val motion = remember(history, ids) {
        // Снимаем позиции до перемера списка. Прокрутка не запускает переход.
        val start = Snapshot.withoutReadObservation { history.last?.positions() }
        val oldIds = history.folders.mapTo(mutableSetOf()) { it.id }
        val added = if (ids.size == oldIds.size + 1) ids.singleOrNull { it !in oldIds } else null
        oldIds.removeAll(ids.toSet())
        val removed = history.folders.filter { it.id in oldIds && start?.containsKey(it.id) == true }
        FolderListMotion(list, start, removed, added)
    }
    SideEffect {
        history.last = motion
        history.folders = folders
    }
    LaunchedEffect(motion, selectedId) {
        if (selectedId != null && motion.createdId == selectedId) {
            val layout = list.layoutInfo
            val row = layout.visibleItemsInfo.find { it.key == selectedId }
            if (row == null || row.offset + row.size > layout.viewportEndOffset) {
                withLibraryMotion { list.animateScrollToItem(ids.indexOf(selectedId)) }
            }
        }
    }
    LaunchedEffect(motion) { motion.run() }
    return motion
}

internal class FolderListMotion(
    private val list: LazyListState,
    private val start: Map<Any, Float>?,
    private val removed: List<Folder>,
    val createdId: Long?
) {
    private val progress = Animatable(if (start == null) 1f else 0f)
    private val running by derivedStateOf { progress.value < 1f }
    private val offsets by derivedStateOf {
        list.layoutInfo.visibleItemsInfo.associate { it.key to it.offset.toFloat() }
    }

    suspend fun run() = progress.animateLibraryTransition(true, 380)

    @Composable
    fun DepartingFolders(content: @Composable (Folder, Modifier) -> Unit) {
        if (!running) return
        for (folder in removed) {
            val top = start?.get(folder.id) ?: continue
            content(folder, Modifier.graphicsLayer {
                val t = (progress.value * 2f).coerceAtMost(1f)
                translationY = top
                translationX = -12.dp.toPx() * t
                alpha = 1f - t
            })
        }
    }

    fun positions() = offsets.mapValues { (id, end) ->
        end + ((start?.get(id) ?: end) - end) * (1f - progress.value)
    }

    fun item(id: Long): Modifier {
        if (!running) return Modifier
        val from = start?.get(id)
        return Modifier.graphicsLayer {
            val t = progress.value
            if (from == null) {
                alpha = t
                translationY = 16.dp.toPx() * (1f - t)
            } else {
                translationY = (from - (offsets[id] ?: from)) * (1f - t)
            }
        }
    }
}
