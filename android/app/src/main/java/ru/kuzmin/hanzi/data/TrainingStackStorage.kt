package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Adapter between the session's stack policy and persisted vocabulary/priority data. */
internal fun HanziDatabase.buildTrainingStack(controller: TrainingSessionController,
    scheduler: CardScheduler, config: SchedulerConfig, candidates: Collection<ScheduledCard>,
    cards: List<HanziCard>, activeIds: List<Long>, drillIds: List<Long>, phraseIds: Set<Long>,
    localIds: Set<Long>, localSetId: Long?, firstHskLevel: Int, learningUserSetId: Long?,
    now: Long): List<ScheduledCard> {
    controller.fixedStack(candidates,drillIds,phraseIds,config.workingStackSize)?.let { return it }
    val active = activeIds.toSet()
    val base = if (controller.local || controller.voluntary) {
        val needsNewCard = candidates.count { it.cardId in localIds && it.status == CardStatus.LEARNING } < config.workingStackSize &&
            candidates.any { it.cardId in localIds && it.status == CardStatus.NEW }
        val priority = if (needsNewCard) getLocalPhraseNewCardPriorities(
            checkNotNull(localSetId), firstHskLevel, candidates, active) else emptyMap()
        scheduler.buildLocalWorkingStack(candidates,localIds + active,now,active,priority)
    } else {
        val allowed = getAvailableTrainingCardIds(firstHskLevel,learningUserSetId)
        val priority = cards.mapIndexed { index, card -> card.id to index }.toMap()
        val byId = cards.associateBy { it.id }
        scheduler.buildWorkingStack(candidates.filter { it.cardId in allowed || it.cardId in active },
            now,priority,reviewCardPriority=curriculumReviewRanks(now),currentActiveIds=active,
            conflicts={ left,right -> trainingStackConflict(byId[left.cardId],byId[right.cardId]) })
    }
    val retries = loadDeferredDrillQueue().ordinary
    return prioritizeMatchingRetryStack(base,candidates + getScheduledCardsByIds(retries.map { it.cardId }),
        retries,config.workingStackSize)
}
