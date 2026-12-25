package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Called only after persisted answers. Never activates foreign NEW words in a local context. */
fun HanziDatabase.replenishLearningStackAfterAnswer(
    before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, config: SchedulerConfig,
    firstHskLevel: Int, learningUserSetId: Long?, localSetId: Long?, now: Long,
    currentActiveIds: Set<Long>?=null,
): List<ScheduledCard> {
    if (!newlyLearnedCards(before, after, now)) return emptyList()
    val localIds = localSetId?.let(::getSetCardIds)
    val stored = if (localSetId != null) getLocalScheduledTrainingCards(localSetId)
        .filter { it.cardId in localIds.orEmpty() } else getScheduledTrainingCards(firstHskLevel, learningUserSetId)
    val actualIds=if(localSetId!=null) null else currentActiveIds ?: dbStackIds()
    val active = stored.filter { it.status == CardStatus.LEARNING && it.difficultUntil <= now && (actualIds==null || it.cardId in actualIds) }
    if (active.size >= config.workingStackSize || stored.none {
        it.status == CardStatus.NEW || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt<=now ||
            it.status==CardStatus.LEARNING && it.difficultUntil in 1..now || actualIds!=null && it.status==CardStatus.LEARNING && it.difficultUntil<=now && it.cardId !in actualIds
    }) return emptyList()
    val priority = if(stored.none { it.status==CardStatus.NEW || it.status==CardStatus.LEARNING &&
        (it.learningOrigin==LearningOrigin.NEW || it.learningOrigin==LearningOrigin.NONE && it.reviewIntervalMillis<=0 && it.successfulReviewCycles==0)
    }) emptyMap() else if (localSetId != null) getLocalPhraseNewCardPriorities(
        localSetId, firstHskLevel, stored, active.mapTo(hashSetOf()) { it.cardId },
    ) else getTrainingCards(firstHskLevel, learningUserSetId = learningUserSetId)
        .mapIndexed { index, card -> card.id to index }.toMap()
    // Keep the existing new/review balance and priority. Already active words
    // remain untouched, and a local refill never borrows foreign NEW words.
    val introduced = CardScheduler(config).buildWorkingStack(
        stored, now, priority,
        reviewCardPriority=if(localSetId==null) curriculumReviewRanks(now) else emptyMap(),
        currentActiveIds=actualIds,
    ).filter { next -> active.none { it.cardId == next.cardId } }
    saveScheduledCards(introduced)
    return introduced
}

private fun HanziDatabase.dbStackIds(): Set<Long> = getTrainingSession()?.activeCardIds.orEmpty().toSet()
