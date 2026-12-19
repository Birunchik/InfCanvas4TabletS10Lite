package com.infinitecanvas.board.presentation.screen.board

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Дебаунс автосохранения: пауза тишины после последней правки.
private const val AUTO_SAVE_DEBOUNCE_MS = 1_500L

// Accessed on Main. Writes can suspend while a newer revision is being edited.
internal class BoardSaveCoordinator(
    private val scope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val nowMs: () -> Long,
    // True when the requested preview was saved or intentionally removed.
    private val persist: suspend (Long, Boolean) -> Boolean
) {
    var currentBoardId: Long? = null
        private set
    private var revision = 0L
    private var savedRevision = 0L
    private var contentRevision = 0L
    private var thumbnailRevision = 0L
    private var deadlineMs = 0L
    private var saveTimerJob: Job? = null
    // Сериализует записи: таймер может сработать, пока предыдущая запись ещё идёт.
    private val saveMutex = Mutex()
    // Флаг «выход уже начат».
    private var isExiting: Boolean = false

    fun attach(boardId: Long) {
        saveTimerJob?.cancel()
        currentBoardId = boardId
        isExiting = false
        revision++
        savedRevision = revision
        contentRevision = revision
    }

    private suspend fun write(boardId: Long, ensureThumbnail: Boolean) {
        if (boardId != currentBoardId) return
        // Check after taking the mutex. An earlier save may already cover this exit.
        val needPreview = contentRevision != thumbnailRevision &&
            (ensureThumbnail || contentRevision > savedRevision)
        if (savedRevision == revision && !needPreview) return
        val snapshotRevision = revision
        val snapshotContent = contentRevision
        val previewSaved = persist(boardId, needPreview)
        if (snapshotRevision < savedRevision) return // A different board was attached.
        savedRevision = snapshotRevision
        if (previewSaved) thumbnailRevision = snapshotContent
    }

    fun flushSaveAndThumbnail(onFinished: (() -> Unit)? = null) {
        val boardId = currentBoardId ?: run {
            onFinished?.invoke()
            return
        }
        if (isExiting) {
            onFinished?.invoke()
            return
        }
        isExiting = true

        saveTimerJob?.cancel()

        applicationScope.launch(dispatcher) {
            withContext(NonCancellable) {
                saveMutex.withLock {
                    do {
                        write(boardId, ensureThumbnail = true)
                    } while (currentBoardId == boardId && revision != savedRevision)
                }
            }
            if (currentBoardId == boardId) {
                isExiting = false
                onFinished?.invoke()
            }
        }
    }

    fun scheduleAutoSave(regenerateThumbnail: Boolean) {
        val boardId = currentBoardId ?: return
        revision++
        if (regenerateThumbnail) contentRevision = revision
        if (isExiting) return // The final flush drains edits made during its write.
        deadlineMs = nowMs() + AUTO_SAVE_DEBOUNCE_MS
        if (saveTimerJob?.isActive == true) return
        saveTimerJob = scope.launch(dispatcher) {
            // Pan and zoom can update the deadline every frame.
            while (true) {
                val remaining = deadlineMs - nowMs()
                if (remaining <= 0) break
                delay(remaining)
            }
            saveTimerJob = null
            val requestedRevision = revision
            withContext(NonCancellable) {
                saveMutex.withLock {
                    if (revision == requestedRevision) write(boardId, ensureThumbnail = false)
                }
            }
        }
    }

    fun close() {
        val boardId = currentBoardId
        if (boardId == null || revision == savedRevision || isExiting) return
        applicationScope.launch(dispatcher) {
            saveMutex.withLock {
                write(boardId, ensureThumbnail = true)
            }
        }
    }
}
