package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Called only after persisted answers. Never activates foreign NEW words in a local context. */
fun HanziDatabase.replenishLearningStackAfterAnswer(
    before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, config: SchedulerConfig,
    firstHskLevel: Int, learningUserSetId: Long?, localSetId: Long?, now: Long,
): List<ScheduledCard> {
    if (!newlyLearnedCards(before, after, now)) return emptyList()
    val localIds = localSetId?.let(::getSetCardIds)
    val stored = if (localSetId != null) getLocalScheduledTrainingCards(localSetId)
        .filter { it.cardId in localIds.orEmpty() } else getScheduledTrainingCards(firstHskLevel, learningUserSetId)
    val active = stored.filter { it.status == CardStatus.LEARNING }
    if (active.size >= config.workingStackSize || stored.none { it.status == CardStatus.NEW }) return emptyList()
    val priority = if (localSetId != null) getLocalPhraseNewCardPriorities(
        localSetId, firstHskLevel, stored, active.mapTo(hashSetOf()) { it.cardId },
    ) else getTrainingCards(firstHskLevel, learningUserSetId = learningUserSetId)
        .mapIndexed { index, card -> card.id to index }.toMap()
    // Keep the existing new/review balance and priority. Already active words
    // remain untouched, and a local refill never borrows foreign NEW words.
    val introduced = CardScheduler(config).buildWorkingStack(
        stored, now, priority,
    ).filter { next -> active.none { it.cardId == next.cardId } }
    saveScheduledCards(introduced)
    return introduced
}
