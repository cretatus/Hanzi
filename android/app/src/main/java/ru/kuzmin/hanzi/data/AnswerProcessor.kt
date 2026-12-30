package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Same transition for a stored answer and its read-only header projection. Callers own the transaction. */
internal fun HanziDatabase.calculateCardAnswer(scheduler: CardScheduler, card: ScheduledCard, correct: Boolean,
    now: Long, type: ExerciseType, credit: Int = 1, mode: CardAnswerMode = CardAnswerMode.ORDINARY,
    individual: Boolean = true): ScheduledCard = pauseDifficultAfterError(card,when (cardAnswerRoute(mode,card,type,correct,credit,now,individual)) {
    CardAnswerRoute.INDIVIDUAL -> answerIndividual(scheduler,card,correct,now,type,credit)
    CardAnswerRoute.MATCHING -> scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(card,type,correct),correct,now)
    CardAnswerRoute.PREPARED_MATCHING -> scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(prepareConsolidation(card),type,correct),correct,now)
    CardAnswerRoute.VOLUNTARY -> scheduler.answerVoluntaryReview(scheduler.prepareExerciseAnswer(card,type,correct),correct,now)
    CardAnswerRoute.HINT -> writingHintResult(card).withExerciseFailure(ExerciseType.WRITE_HANZI)
    CardAnswerRoute.UNCHANGED -> card
    CardAnswerRoute.CLEAR_FIRST_REVIEW -> scheduler.prepareExerciseAnswer(card,type,correct).copy(reviewFirstPending=false)
},now)

/** Record each failed pair once; sequence steps and both matching boards share the correction policy. */
internal fun HanziDatabase.recordPairWithCorrections(left: Long, right: Long, scheduler: CardScheduler, now: Long,
    session: TrainingSession? = null, allowLearned: Boolean = false,
    type: ExerciseType = ExerciseType.WORD_MATCH, ordinaryRetries: Boolean = false,
    previouslyLearned: Set<Long> = emptySet()): List<ScheduledCard> = withAnswerTransaction {
    val updated = recordWordMatchingPair(left,right,scheduler,now,session,allowLearned,type,previouslyLearned)
    // The durable per-type debt scenario now replaces the old immediate retry queues.
    updated
}

/** Scored corrections do not replace the paused main session; only its streak changes. */
internal fun HanziDatabase.commitCardCorrection(correction: CardCorrection, type: ExerciseType, correct: Boolean,
    scheduler: CardScheduler, now: Long, mainStreak: Int?): ScheduledCard = withAnswerTransaction {
    clearPendingCardFailure()
    val old = getScheduledCardsByIds(listOf(correction.cardId)).single()
    val updated = calculateCardAnswer(scheduler,old,correct,now,type,mode=CardAnswerMode.CORRECTION)
    saveScheduledCards(listOf(updated))
    recordAnswer(correction.cardId,correct,exerciseType=type.name,answeredAt=now)
    val queue = loadDeferredDrillQueue().recordCorrection(correction.cardId,correction.exerciseType)
    saveDeferredDrillQueue(if (correct) queue.correctionAnswered(correction.cardId,true,old.cycleErrors>=2 || old.repairPending)
        else queue.correctionFailed(correction.cardId,type))
    if (mainStreak != null) getTrainingSession()?.let { saveTrainingSession(it.copy(correctStreak=mainStreak)) }
    getScheduledCardsByIds(listOf(correction.cardId)).single()
}

internal fun HanziDatabase.completeGuidedCorrection(card: ScheduledCard, now: Long, writingHanzi: String? = null): ScheduledCard = withAnswerTransaction {
    val changed = finishEducationalPractice(card,now)
    saveScheduledCards(listOf(changed))
    val scenarios = loadDebtScenarios()
    saveDebtScenarios(scenarios.guided(card.cardId, debtScenarioActiveIds,immediateRepair = true))
    if (writingHanzi != null) getCardsByIds(listOf(card.cardId)).firstOrNull()?.let { recordGuidedWritingCharacter(it, writingHanzi) }
    saveDeferredDrillQueue(loadDeferredDrillQueue().finishCorrection(card.cardId))
    changed
}

/** Commit the word and its independent glyph progress together, once per completed word. */
internal fun HanziDatabase.recordDrawnPhraseWord(cardId: Long, successfulGlyphs: List<Pair<String, Int>>,
    hints: Int, scheduler: CardScheduler, config: SchedulerConfig, now: Long,
    previouslyLearned: Set<Long>): Triple<ScheduledCard, MatchingBalanceEvent, Set<Long>> = withAnswerTransaction {
    val before = getScheduledCardsByIds(listOf(cardId)).single()
    val learned = learnedMatchingWordIds(listOf(before), now)
    val protected = previouslyLearned + learned
    successfulGlyphs.forEach { (hanzi, strokes) -> recordWritingResult(cardId, hanzi, strokes, true) }
    val prepared = prepareConsolidation(before)
    val mastery = cardMastery(cardId, ExerciseType.SENTENCE_WRITING to (hints == 0))
    val withDebt = scheduler.prepareExerciseAnswer(prepared, ExerciseType.SENTENCE_WRITING, hints == 0, closeDebt = false)
    val updated = if (before.difficultUntil > now) before else pauseDifficultAfterError(before,scheduler.answerDrawnPhraseWord(withDebt.copy(masteryComplete = mastery.complete,
        practicePending = !mastery.complete || !prepared.writingComplete), hints, now, cardId in protected),now)
    saveScheduledCards(listOf(updated))
    recordAnswer(cardId, hints == 0, exerciseType = ExerciseType.SENTENCE_WRITING.name)
    if (hints > 0) {
        val queue = loadDeferredDrillQueue()
        saveDeferredDrillQueue(if (updated.status == CardStatus.LEARNING) queue.includeStackFailure(cardId) else queue)
    }
    val counts = matchingCycleCorrectCounts(listOf(before), config.correctAnswersPerCycle, now, config.reviewStartingCorrectAnswers)
    val loss = ((counts[cardId] ?: 0) - updated.cycleCorrect).coerceAtLeast(0)
    val event = if (hints == 0) MatchingBalanceEvent(cardId, cardId, correctCredit = if (cardId in protected) 0 else 1)
        else MatchingBalanceEvent(cardId, cardId, leftLost = loss, correct = false)
    Triple(updated, event, protected)
}
