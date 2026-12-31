package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Discard only the exercise plan; answers, word states and timers remain durable. */
internal fun HanziDatabase.clearTrainingPlan() = withAnswerTransaction {
    recoverPendingCardFailure()
    writableDatabase.delete("training_session",null,null)
    writableDatabase.delete("application_settings","key=? OR key LIKE ?",
        arrayOf(DEFERRED_DRILL_KEY,"study:session:%"))
    writableDatabase.delete("application_settings", "key LIKE ?", arrayOf("study:phrase-interlude:%"))
    clearFirstLearningWritingQueue()
    val scenarios = loadDebtScenarios()
    val pending = scenarios.entries.filter { it.stage == DebtStage.GUIDED }
    if (pending.isNotEmpty()) {
        saveDebtScenarios(scenarios.copy(entries = scenarios.entries.map {
            if (it.stage == DebtStage.GUIDED) it.copy(stage = DebtStage.REPAIR) else it
        }))
    }
    Unit
}

/** Adapter between the session's stack policy and persisted vocabulary/priority data. */
internal fun HanziDatabase.buildTrainingStack(controller: TrainingSessionController,
    scheduler: CardScheduler, config: SchedulerConfig, candidates: Collection<ScheduledCard>,
    cards: List<HanziCard>, activeIds: List<Long>, drillIds: List<Long>, phraseIds: Set<Long>,
    localIds: Set<Long>, localSetId: Long?, firstHskLevel: Int, learningUserSetId: Long?,
    now: Long): List<ScheduledCard> {
    val queue = loadDeferredDrillQueue()
    val queuedIds = (queue.stackFailures + queue.ordinary.map { it.cardId } + activeIds + drillIds).toSet()
    val validQueuedIds = getCardsByIds(queuedIds.toList()).filter { card ->
        card.hanzi.trim().let { it.isNotEmpty() && !it.all(Char::isDigit) }
    }.mapTo(hashSetOf()) { it.id }
    // A resumed plan describes IDs, never the authoritative scheduler state.
    // Refresh the retained words (including a debt closed in another mode).
    val currentQueuedStates = getScheduledCardsByIds(queuedIds).filter { it.cardId in validQueuedIds }
    val all = (candidates + currentQueuedStates).filter { it.cardId !in queuedIds || it.cardId in validQueuedIds }.associateBy { it.cardId }.values
    val retained = retainLearningStack(activeIds.filter { it in validQueuedIds },queue.stackFailures,all,now)
    // Embedded series still follow their own plan; the parent owns the word stack.
    controller.fixedStack(all,drillIds.filter { it in validQueuedIds },phraseIds,config.workingStackSize)?.let {
        return if(controller.embedded) it else (it+retained).distinctBy { card -> card.cardId }
    }
    if (retained.size>=config.workingStackSize) return retained
    val active = retained.mapTo(mutableSetOf()) { it.cardId }
    val base = if (controller.local || controller.voluntary) {
        val needsNewCard = candidates.count { it.cardId in localIds && it.status == CardStatus.LEARNING } < config.workingStackSize &&
            candidates.any { it.cardId in localIds && it.status == CardStatus.NEW }
        val priority = if (needsNewCard) getLocalPhraseNewCardPriorities(
            checkNotNull(localSetId), firstHskLevel, candidates, active) else emptyMap()
        val latest = getLocalScheduledTrainingCards(checkNotNull(localSetId))
        scheduler.buildLocalWorkingStack(latest + all + curriculumUnstudiedCards(),localIds,now,active,priority,
            dictionaryRanks = curriculumCardRanks())
    } else {
        val ranks = curriculumCardRanks()
        val priority = cards.mapIndexed { index, card -> card.id to index }.toMap()
        val byId = cards.associateBy { it.id }
        scheduler.buildWorkingStack((all + curriculumUnstudiedCards()).distinctBy { it.cardId }
            .filter { it.cardId in ranks || it.cardId in active },
            now,priority,reviewCardPriority=curriculumReviewRanks(now),currentActiveIds=active,
            newDictionaryRanks=ranks,
            conflicts={ left,right -> trainingStackConflict(byId[left.cardId],byId[right.cardId]) })
    }
    val retries = queue.ordinary.filter { it.cardId in validQueuedIds }
    return prioritizeMatchingRetryStack(mergeLearningStack(retained,base,config.workingStackSize),all + getScheduledCardsByIds(retries.map { it.cardId }),
        retries,config.workingStackSize)
}
