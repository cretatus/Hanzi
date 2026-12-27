package ru.kuzmin.hanzi.training

/** Keep every unfinished session word, including failed words admitted above the configured limit. */
internal fun retainLearningStack(current: Collection<Long>, failures: Collection<Long>, states: Collection<ScheduledCard>, now: Long): List<ScheduledCard> {
    val byId = states.associateBy { it.cardId }
    return (current+failures).distinct().mapNotNull(byId::get).filter { it.status==CardStatus.LEARNING && it.difficultUntil<=now }
}

internal fun mergeLearningStack(retained: List<ScheduledCard>, candidates: List<ScheduledCard>, capacity: Int): List<ScheduledCard> =
    retained + candidates.filterNot { next -> retained.any { it.cardId==next.cardId } }
        .take((capacity-retained.size).coerceAtLeast(0))

/** Refreshing a learned word is not a new successful cycle or an extra progress point. */
internal fun ScheduledCard.refreshLearnedTimer(now: Long): ScheduledCard =
    if (isAvailableForVoluntaryReview(now)) withAnnualReview(now).let { timed ->
        if (timed.reviewIntervalMillis>0) timed.copy(nextReviewAt=now+timed.reviewIntervalMillis) else timed
    } else this

/** An unused alternative earns limited recognition credit, never graduating from this alone. */
internal fun phraseDistractorSuccess(card: ScheduledCard, config: SchedulerConfig, now: Long): ScheduledCard {
    if (card.isAvailableForVoluntaryReview(now)) return card.refreshLearnedTimer(now)
    if (card.status==CardStatus.NEW || card.difficultUntil>now) return card
    val scheduler = CardScheduler(config)
    val active = scheduler.beginCycle(card)
    if (active.cycleCorrect>=config.correctAnswersPerCycle-1) return active.copy(cycleCorrect=config.correctAnswersPerCycle-1)
    return scheduler.answer(active,true,now)
}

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
