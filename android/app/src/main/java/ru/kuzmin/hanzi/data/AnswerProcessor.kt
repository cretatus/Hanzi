package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Same transition for a stored answer and its read-only header projection. Callers own the transaction. */
internal fun HanziDatabase.calculateCardAnswer(scheduler: CardScheduler, card: ScheduledCard, correct: Boolean,
    now: Long, type: ExerciseType, credit: Int = 1, mode: CardAnswerMode = CardAnswerMode.ORDINARY,
    individual: Boolean = true): ScheduledCard = when (cardAnswerRoute(mode,card,type,correct,credit,now,individual)) {
    CardAnswerRoute.INDIVIDUAL -> answerIndividual(scheduler,card,correct,now,type,credit)
    CardAnswerRoute.MATCHING -> scheduler.answerPhraseMatching(card,correct,now)
    CardAnswerRoute.PREPARED_MATCHING -> scheduler.answerPhraseMatching(prepareConsolidation(card),correct,now)
    CardAnswerRoute.VOLUNTARY -> scheduler.answerVoluntaryReview(card,correct,now)
    CardAnswerRoute.HINT -> writingHintResult(card)
    CardAnswerRoute.UNCHANGED -> card
    CardAnswerRoute.CLEAR_FIRST_REVIEW -> card.copy(reviewFirstPending=false)
}

/** Record each failed pair once; sequence steps and both matching boards share the correction policy. */
internal fun HanziDatabase.recordPairWithCorrections(left: Long, right: Long, scheduler: CardScheduler, now: Long,
    session: TrainingSession? = null, allowLearned: Boolean = false,
    type: ExerciseType = ExerciseType.WORD_MATCH, ordinaryRetries: Boolean = false): List<ScheduledCard> = withAnswerTransaction {
    val updated = recordWordMatchingPair(left,right,scheduler,now,session,allowLearned,type)
    if (left != right) {
        var queue = loadDeferredDrillQueue()
        listOf(left,right).distinct().forEach {
            queue = if (ordinaryRetries) queue.recordOrdinaryMatchingFailure(it) else queue.recordCorrection(it,type)
        }
        saveDeferredDrillQueue(queue)
    }
    updated
}

/** Scored corrections do not replace the paused main session; only its streak changes. */
internal fun HanziDatabase.commitCardCorrection(correction: CardCorrection, type: ExerciseType, correct: Boolean,
    scheduler: CardScheduler, now: Long, mainStreak: Int?): ScheduledCard = withAnswerTransaction {
    val old = getScheduledCardsByIds(listOf(correction.cardId)).single()
    val updated = calculateCardAnswer(scheduler,old,correct,now,type,mode=CardAnswerMode.CORRECTION)
    saveScheduledCards(listOf(updated))
    recordAnswer(correction.cardId,correct,exerciseType=type.name)
    val queue = loadDeferredDrillQueue().recordCorrection(correction.cardId,correction.exerciseType)
    saveDeferredDrillQueue(if (correct) queue.correctionAnswered(correction.cardId,true,old.cycleErrors>=2 || old.repairPending)
        else queue.correctionFailed(correction.cardId,type))
    if (mainStreak != null) getTrainingSession()?.let { saveTrainingSession(it.copy(correctStreak=mainStreak)) }
    getScheduledCardsByIds(listOf(correction.cardId)).single()
}

internal fun HanziDatabase.completeGuidedCorrection(card: ScheduledCard, now: Long): ScheduledCard = withAnswerTransaction {
    val changed = finishEducationalPractice(card,now)
    saveDeferredDrillQueue(loadDeferredDrillQueue().finishCorrection(card.cardId))
    changed
}
