package ru.kuzmin.hanzi.training

/** Detect the transition, not another answer to an already learned word. */
fun newlyLearnedCards(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, now: Long): Boolean {
    fun learned(card: ScheduledCard) = card.status == CardStatus.MASTERED ||
        card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now
    return after.any { (id, card) -> learned(card) && before[id]?.let { !learned(it) } == true }
}

/** Keep waiting order and a mandatory correction; append newly available phrases once. */
fun <T> refreshNewPhraseQueue(queue: List<T>, available: List<T>, learnedIds: Set<Long>,
    retryId: Long?, id: (T) -> Long): List<T> =
    (queue.filter { id(it) !in learnedIds || id(it) == retryId } + available.filter { id(it) !in learnedIds })
        .distinctBy(id)
