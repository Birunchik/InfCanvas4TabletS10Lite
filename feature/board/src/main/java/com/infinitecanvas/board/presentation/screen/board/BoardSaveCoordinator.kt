package com.infinitecanvas.board.presentation.screen.board

import kotlin.time.Duration.Companion.milliseconds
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
private val AUTO_SAVE_DEBOUNCE = 1_500L.milliseconds

// Accessed on Main. Writes can suspend while a newer revision is being edited.
internal class BoardSaveCoordinator(
    private val scope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val persist: suspend (Long, Boolean) -> Unit
) {
    var currentBoardId: Long? = null
        private set
    private var revision = 0L
    private var savedRevision = 0L
    // Один активный таймер на все правки: scheduleAutoSave отменяет предыдущий,
    // то есть это дебаунс, а не очередь последовательных записей.
    private var saveTimerJob: Job? = null
    // Запрос «перегенерировать превью» переживает схлопывание нескольких правок в один таймер.
    private var pendingThumbnailRequest: Boolean = false
    // Сериализует записи: таймер может сработать, пока предыдущая запись ещё идёт.
    private val saveMutex = Mutex()
    // Флаг «выход уже начат».
    private var isExiting: Boolean = false

    fun attach(boardId: Long) {
        saveTimerJob?.cancel()
        currentBoardId = boardId
        pendingThumbnailRequest = false
        isExiting = false
        revision++
        savedRevision = revision
    }

    private suspend fun write(boardId: Long, regenerateThumbnail: Boolean) {
        if (boardId != currentBoardId) return
        val snapshotRevision = revision
        persist(boardId, regenerateThumbnail)
        if (snapshotRevision == revision) savedRevision = snapshotRevision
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
                        write(boardId, regenerateThumbnail = true)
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
        if (isExiting) return // The final flush drains edits made during its write.
        pendingThumbnailRequest = pendingThumbnailRequest || regenerateThumbnail
        saveTimerJob?.cancel()
        saveTimerJob = scope.launch(dispatcher) {
            delay(AUTO_SAVE_DEBOUNCE)
            val wantThumbnail = pendingThumbnailRequest
            pendingThumbnailRequest = false
            withContext(NonCancellable) {
                saveMutex.withLock {
                    write(boardId = boardId, regenerateThumbnail = wantThumbnail)
                }
            }
        }
    }

    fun close() {
        val boardId = currentBoardId
        if (boardId == null || revision == savedRevision || isExiting) return
        applicationScope.launch {
            saveMutex.withLock {
                write(boardId = boardId, regenerateThumbnail = true)
            }
        }
    }
}
