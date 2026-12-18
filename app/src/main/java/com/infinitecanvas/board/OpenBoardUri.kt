package com.infinitecanvas.board

import android.content.Intent
import android.net.Uri

/**
 * URI доски из входящего интента «Открыть с помощью» (`ACTION_VIEW`).
 *
 * Возвращает `null` для обычного запуска с лаунчера (`ACTION_MAIN`), для share-интентов
 * (`ACTION_SEND`) и для схем, которые [BoardTransfer][com.infinitecanvas.board.domain.port.BoardTransfer]
 * не умеет читать (`http`, `javascript`, ...). Свой формат проверять здесь не нужно:
 * чужой файл всё равно отклонит `BoardTransfer` с понятной ошибкой импорта.
 *
 * `content://` — основной вариант (SAF/файловые менеджеры), `file://` оставлен для
 * старых файловых менеджеров.
 */
internal fun openBoardUri(intent: Intent?): Uri? {
    if (intent == null || intent.action != Intent.ACTION_VIEW) return null
    val data = intent.data ?: return null
    return data.takeIf { it.scheme == "content" || it.scheme == "file" }
}
