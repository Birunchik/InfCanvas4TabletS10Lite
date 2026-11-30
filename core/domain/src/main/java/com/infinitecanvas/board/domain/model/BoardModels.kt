package com.infinitecanvas.board.domain.model


// Лёгкая проекция для списков: геометрии здесь нет, она читается только в
// loadBoard — список досок не должен тянуть бинарные файлы.
data class BoardSummary(
    val id: Long,
    val folderId: Long?,
    val title: String,
    val updatedAt: Long,
    val thumbnailPath: String?,
    val strokesCount: Int,
    val isPinned: Boolean = false
)

/**
 * Как сортировать доски на Home. Домен не знает про UI, поэтому сам enum
 * живёт здесь, а направление (asc/desc) — часть значения.
 *
 * NOTE: порядок констант НЕ является частью бинарного/БД-контракта (в отличие
 * от [BrushType]): это чисто пресентационный enum, переставлять безопасно.
 */
enum class BoardSortOrder {
    /** Дата изменения, новые сверху (поведение по умолчанию). */
    UPDATED_AT_DESC,

    /** Дата изменения, старые сверху. */
    UPDATED_AT_ASC,

    /** По алфавиту названия, A→Z. */
    TITLE_ASC,

    /** По алфавиту названия, Z→A. */
    TITLE_DESC
}

/**
 * Применяет порядок сортировки к уже загруженному списку. Сортирует in-memory,
 * а не в SQL: число досок невелико, а единую логику проще держать в домене
 * и тестировать без Robolectric.
 *
 * Закреплённые доски ВСЕГДА идут первыми — это приоритет поверх выбранной
 * сортировки, а не отдельный режим. Внутри группы (закреплённые/обычные)
 * применяется выбранный [order].
 */
fun List<BoardSummary>.sortedForDisplay(order: BoardSortOrder): List<BoardSummary> =
    sortedWith(
        // Сначала закреплённые (isPinned=true), затем внутри группы — по order.
        compareByDescending<BoardSummary> { it.isPinned }
            .thenComparing(byOrder(order))
    )

private fun byOrder(order: BoardSortOrder): Comparator<BoardSummary> =
    when (order) {
        BoardSortOrder.UPDATED_AT_DESC -> compareByDescending { it.updatedAt }
        BoardSortOrder.UPDATED_AT_ASC -> compareBy { it.updatedAt }
        BoardSortOrder.TITLE_ASC -> compareBy { it.title.lowercase() }
        BoardSortOrder.TITLE_DESC -> compareByDescending { it.title.lowercase() }
    }
// summary.thumbnailPath может отставать от содержимого: превью перегенерируется
// не при каждом сохранении, а null в saveBoardContent означает «оставить старое».
data class BoardDocument(
    val summary: BoardSummary,
    val strokes: List<Stroke>,
    val images: List<BoardImage> = emptyList(),
    val viewport: ViewportState,
    val settings: BoardSettings = BoardSettings()
)