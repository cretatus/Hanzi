package ru.kuzmin.hanzi.training

/** Read-only scheduler snapshot; opening the preview must never shuffle a round. */
internal data class TrainingQueueContext(
    val stackIds: List<Long>,
    val roundIds: List<Long>,
    val dictionaryName: String? = null,
    val phraseMode: Boolean = false,
)

internal data class TrainingQueuePreview(
    val currentId: Long?,
    val upcomingIds: List<Long>,
    val otherIds: List<Long>,
)

/** An embedded correction displays its parent's stack, including an external corrected word. */
internal fun correctionQueueContext(parent: TrainingQueueContext, correctionId: Long): TrainingQueueContext =
    parent.copy(stackIds = (parent.stackIds + correctionId).distinct())

internal fun trainingQueuePreview(context: TrainingQueueContext, currentId: Long, repeatCurrent: Boolean): TrainingQueuePreview {
    val stack = context.stackIds.distinct()
    val active = stack.toSet()
    val upcoming = buildList {
        if (repeatCurrent && currentId in active) add(currentId)
        addAll(context.roundIds.filter { it != currentId && it in active })
    }.distinct()
    return TrainingQueuePreview(currentId.takeIf { it in active }, upcoming,
        stack.filter { it != currentId && it !in upcoming })
}
