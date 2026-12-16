package ru.kuzmin.hanzi.training

/** Only a newly completed local cycle can finish a local word session. */
fun localWordsCompletedAfterAnswer(
    localIds: Set<Long>, before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, now: Long,
): Boolean {
    fun learned(card: ScheduledCard?) = card?.status == CardStatus.MASTERED ||
        (card?.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now)
    return localIds.isNotEmpty() &&
        localIds.any { before[it]?.status == CardStatus.LEARNING && learned(after[it]) } &&
        localIds.all { learned(after[it]) }
}
