package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

internal data class TrainingAnswer(
    val question: TrainingQuestion,
    val exerciseType: ExerciseType,
    val selected: String?,
    val ok: Boolean,
    val correctCredit: Int,
    val neutralWriting: Boolean,
    val skippedWriting: Boolean,
    val now: Long,
    val previousStates: Map<Long, ScheduledCard>,
    val activeIds: List<Long>,
    val isWordDrill: Boolean,
    val voluntaryReview: Boolean,
    val phraseTrainingSetId: Long?,
    val phraseInterludeKey: String,
    val coverPhraseCycle: Boolean,
    val correctionAttempt: Boolean,
    val keyboardEnabled: Boolean,
    val sequentialErrors: Boolean,
    val sequentialDebtWords: Set<Long>,
    val sequentialSuccessfulIds: Set<Long>,
    val writingStrokeCount: Int?,
    val assemblyQuestionCycle: Long,
    val history: ExerciseHistoryContext,
    val admitNewPhraseWords: Boolean = false,
    val keyboardPhraseHintedWords: Set<String> = emptySet(),
)

internal data class RecordedTrainingAnswer(
    val states: Map<Long, ScheduledCard>,
    val card: ScheduledCard? = null,
    val phraseCorrect: Boolean? = null,
    val invalidatedHistory: Set<Long> = emptySet(),
    val keyboardGapCount: Int? = null,
    val initializeKeyboardGaps: Boolean = false,
    val assemblyCompleted: Boolean = false,
    val translationSuccessAt: Long? = null,
    val sharedActiveCardFinished: Boolean = false,
)

/** Caller owns the transaction that also saves the new session plan. */
internal fun HanziDatabase.recordTrainingAnswer(answer: TrainingAnswer, scheduler: CardScheduler,
    schedulerConfig: SchedulerConfig): RecordedTrainingAnswer = with(answer) {
    val answeredCard = question.card
    val invalidateHistory = mutableSetOf<Long>()
    var keyboardGapCount: Int? = null
    var initializeKeyboardGaps = false
    var assemblyCompleted = false
    var translationSuccessAt: Long? = null
    clearPendingCardFailure()
    if (isWordDrill) {
        val queue = loadDeferredDrillQueue()
        if (queue.seriesIds != null) {
            saveDeferredDrillQueue(queue.finishSeriesAnswer(answeredCard.id, exerciseType,
                ok && !neutralWriting && !skippedWriting))
        } else if (!ok || neutralWriting || skippedWriting) {
            val failure = DeferredDrillItem(answeredCard.id, exerciseType)
            saveDeferredDrillQueue(queue.recordFailure(failure))
        }
    }
    val confused = if (ok) null else question.optionCards[selected]?.takeIf { it.id != answeredCard.id }
        ?.let { recordConfusedChoice(it.id, schedulerConfig, now, if(exerciseType.descriptor.contextual) ExerciseType.HANZI_TO_TRANSLATION else exerciseType) }
    confused?.let { invalidateHistory.add(it.cardId) }
    val statesWithConfusion = if (confused == null) previousStates else previousStates + (confused.cardId to confused)
    if (voluntaryReview) {
        val reviewed = recordVoluntaryReviewAnswer(answeredCard.id, ok, exerciseType, scheduler, history)
        invalidateHistory.add(answeredCard.id)
        return@with RecordedTrainingAnswer(statesWithConfusion + (reviewed.cardId to reviewed), reviewed,
            invalidatedHistory = invalidateHistory)
    }

    if (exerciseType == ExerciseType.WRITE_HANZI && (!ok || neutralWriting || correctCredit < 0)) {
        question.writingHanzi?.let { failedGlyph -> recordFailedWritingCharacter(answeredCard, failedGlyph) }
    }
    val admitted = if (admitNewPhraseWords) admitAnsweredPhraseWords(newPhraseGapCardIds(question), scheduler, now)
        else emptyMap()
    val creditedPhraseCardIds = question.phrase?.let { phrase ->
        val ids = if (exerciseType == ExerciseType.SENTENCE_ORDER || exerciseType == ExerciseType.KEYBOARD_PHRASE)
            getSentenceOrderCreditedCardIds(phrase.id, checkNotNull(question.sentenceOrderTask).missingWords)
        else phrase.linkedCardIds.distinct()
        if (admitNewPhraseWords) getScheduledCardsByIds(ids).filter { it.status != CardStatus.NEW }.map { it.cardId }
        else ids
    }.orEmpty()
    val phraseModeAnswer = (phraseTrainingSetId != null) && question.phrase != null
    val cleanAssembly = ok && !sequentialErrors &&
        (exerciseType==ExerciseType.SENTENCE_ORDER || exerciseType.isSequential)
    if (coverPhraseCycle && question.phrase != null) {
        val testedIds = if (exerciseType.isSequential) question.sequentialSteps.map { it.target.id }
            else if (exerciseType == ExerciseType.SENTENCE_ORDER || exerciseType == ExerciseType.KEYBOARD_PHRASE)
                creditedPhraseCardIds else listOf(answeredCard.id)
        recordPhraseCycleCoverage(getScheduledCardsByIds(testedIds.distinct()))
    }
    question.phrase?.let { practicedPhrase ->
        recordPhraseDrawingCycle(practicedPhrase.id, exerciseType, cleanAssembly)
        val task = question.sentenceOrderTask
        if (exerciseType == ExerciseType.SENTENCE_ORDER && task != null) {
            if (!ok) {
                saveStudyValue("cycle-phrase-reset:${practicedPhrase.id}", now.toString())
                saveStudyValue("cycle-phrase-drawing:${practicedPhrase.id}", null)
            } else if (task.isFullAssembly && task.tokens.size - task.answerSize >= 5) {
                saveStudyValue("cycle-phrase-keyboard-ready:${practicedPhrase.id}", now.toString())
            }
        }
    }
    val phraseRecognitionKey = "context-" + java.util.UUID.randomUUID().toString() +
        "-anchor-" + rotationAnchorKey(answeredCard)
    val timerUpdates = if (cleanAssembly) recordCleanPhraseRecognition(question,schedulerConfig,
        now,phraseRecognitionKey,activeIds.toSet(),history) else emptyMap()
    val basePhraseStates = previousStates + admitted + timerUpdates
    val hintedCardIds = if (exerciseType == ExerciseType.KEYBOARD_PHRASE && keyboardPhraseHintedWords.isNotEmpty()) {
        question.phrase?.let { phrase -> getSentenceOrderCreditedCardIds(phrase.id, keyboardPhraseHintedWords) }.orEmpty().toSet()
    } else emptySet()
    val hintedStates = hintedCardIds.mapNotNull { id ->
        basePhraseStates[id]?.let { previous ->
            val started = if (previous.status == CardStatus.NEW) scheduler.beginCycle(previous) else previous
            val penalized = if (started.difficultUntil > now) started else scheduler.answerMatchingError(started, now)
            id to penalized.withExerciseFailure(exerciseType)
        }
    }.toMap()
    if (hintedStates.isNotEmpty()) {
        saveScheduledCards(hintedStates.values.toList())
        question.phrase?.let { phrase ->
            val cards = getCardsByIds(hintedCardIds).associateBy { it.id }
            hintedCardIds.forEach { id -> cards[id]?.let { recordDebtPhrase(it, exerciseType, phrase.content) } }
        }
    }
    val phraseBaseStates = basePhraseStates + hintedStates
    val sharedContextPhraseCredit = !phraseModeAnswer && ok && !exerciseType.isSequential &&
        (exerciseType.descriptor.contextual || exerciseType == ExerciseType.KEYBOARD_PHRASE) && question.phrase != null
    if (exerciseType.descriptor.contextual || exerciseType.isSequential || exerciseType == ExerciseType.KEYBOARD_PHRASE)
        question.phrase?.let { recordPhraseExerciseResult(it.id,exerciseType,ok && !sequentialErrors) }
    if (phraseModeAnswer) {
        val phrase = checkNotNull(question.phrase)
        val phraseId = phrase.id
        val attemptKey = phraseRecognitionKey
        val phraseCorrect = ok && (!exerciseType.isSequential || !sequentialErrors)
        saveStudyValue(phraseInterludeKey,
            if (phraseCorrect) null else "ready|$phraseId|${exerciseType.name}")
        recordPhraseTrainingAttempt(checkNotNull(phraseTrainingSetId), phraseCorrect, attemptKey)
        if (!correctionAttempt) recordPhraseAnswer(phraseId, phraseCorrect)
        if (keyboardEnabled) recordPhraseKeyboardRotation(phrase, exerciseType == ExerciseType.KEYBOARD_PHRASE)
        if (exerciseType.isSequential) {
            if (phraseCorrect) {
                recordKeyboardAssemblySuccess(phraseId,now)
                if (keyboardEnabled) initializeKeyboardGaps = true
            }
            return@with RecordedTrainingAnswer(phraseBaseStates, phraseCorrect = phraseCorrect,
                invalidatedHistory = invalidateHistory, initializeKeyboardGaps = initializeKeyboardGaps)
        }
        val task = checkNotNull(question.sentenceOrderTask)
        if (exerciseType == ExerciseType.KEYBOARD_PHRASE) {
            recordKeyboardPhraseAnswer(phraseId,task.answerSize,task.words.size,ok)
            keyboardGapCount = nextKeyboardGapCount(task.answerSize,task.words.size,ok)
        } else {
            if (!correctionAttempt) recordSentenceOrderAnswer(phraseId, ok, task.isFullAssembly,
                task.words.size, task.difficultyLevel)
            else if (!ok) recordSentenceOrderError(phraseId)
            else if (ok && task.isFullAssembly) confirmCorrectedFullAssembly(phraseId)
            if (ok && task.isFullAssembly && keyboardEnabled) initializeKeyboardGaps = true
        }
        // Only hidden words are evidence in a template exercise.
        // An error in a dedicated phrase session resets only the phrase
        // streak: it must not penalise any word card.
        val updatedStates = if (ok && !correctionAttempt) {
            val linkedCardIds = creditedPhraseCardIds.filterNot { it in hintedCardIds }
            val storedStates = getScheduledCardsByIds(linkedCardIds).associateBy { it.cardId }
            val updatedCards = linkedCardIds.mapNotNull { cardId ->
                val previous = phraseBaseStates[cardId] ?: storedStates[cardId]
                    ?: return@mapNotNull null
                when {
                    previous.status == CardStatus.MASTERED -> previous
                    previous.status == CardStatus.REVIEW_WAITING && previous.nextReviewAt > now -> previous
                    else -> scheduler.answer(scheduler.prepareExerciseAnswer(scheduler.beginCycle(prepareConsolidation(previous)), exerciseType, true,
                        closeDebt = exerciseType !in previous.exerciseDebts || debtCanClose(previous.cardId, exerciseType, now)), true, now)
                }
            }
            saveScheduledCards(updatedCards)
            linkedCardIds.forEach { cardId ->
                recordAnswer(cardId, true, correctCredit, exerciseType.name, attemptKey, history = history)
            }
            phraseBaseStates + updatedCards.associateBy { it.cardId }
        } else if (ok) {
            val closed = getScheduledCardsByIds(creditedPhraseCardIds.filterNot { it in hintedCardIds }).mapNotNull { previous ->
                completeReadyDebt(scheduler, previous, exerciseType, now).takeIf { it != previous }
            }
            saveScheduledCards(closed)
            phraseBaseStates + closed.associateBy { it.cardId }
        } else phraseBaseStates
        hintedCardIds.forEach { cardId ->
            recordAnswer(cardId, false, exerciseType = exerciseType.name, attemptKey = attemptKey, history = history)
        }
        return@with RecordedTrainingAnswer(updatedStates, phraseCorrect = ok,
            invalidatedHistory = invalidateHistory, keyboardGapCount = keyboardGapCount,
            initializeKeyboardGaps = initializeKeyboardGaps)
    }
    // Persist task-specific progress before testing completion gates.
    recordToneProgress(question.card,question.toneSyllableIndex,question.toneGridLevel,ok,now)
    if(exerciseType == ExerciseType.WRITE_HANZI) question.writingHanzi?.let { written ->
        writingStrokeCount?.let { recordWritingResult(answeredCard.id, written, it, ok && !neutralWriting && !skippedWriting) }
    }
    if(exerciseType == ExerciseType.KEYBOARD_PHRASE) question.phrase?.let { phrase ->
        val task = checkNotNull(question.sentenceOrderTask)
        recordKeyboardPhraseAnswer(phrase.id,task.answerSize,task.words.size,ok)
        keyboardGapCount = nextKeyboardGapCount(task.answerSize,task.words.size,ok)
        recordPhraseKeyboardRotation(phrase,true)
    }
    if(exerciseType == ExerciseType.SENTENCE_ORDER) question.phrase?.let { phrase ->
        val task = checkNotNull(question.sentenceOrderTask)
        recordSentenceOrderAnswer(phrase.id,ok,task.isFullAssembly,task.words.size,task.difficultyLevel)
        if(ok && task.isFullAssembly && keyboardEnabled) initializeKeyboardGaps = true
    }
    if (ok && !sequentialErrors && (exerciseType == ExerciseType.SENTENCE_ORDER || exerciseType.isSequential)) {
        question.phrase?.let { phrase ->
            if (keyboardEnabled) recordPhraseKeyboardRotation(phrase,false)
            recordAssemblySuccess(phrase.id, now)
            if(exerciseType.isSequential) {
                recordKeyboardAssemblySuccess(phrase.id,now)
                if(keyboardEnabled) initializeKeyboardGaps = true
            }
            recordAssemblyCycleSuccess(answeredCard, assemblyQuestionCycle, phrase)
            assemblyCompleted = true
        }
    }
    var sharedContextUpdatedCards = emptyList<ScheduledCard>()
    var sharedContextCreditedCardIds = emptyList<Long>()
    val updated = when {
        sharedContextPhraseCredit && !(isWordDrill && previousStates.getValue(answeredCard.id).status != CardStatus.LEARNING) -> {
            sharedContextCreditedCardIds = creditedPhraseCardIds.filterNot { it in hintedCardIds }
            val storedStates = getScheduledCardsByIds(sharedContextCreditedCardIds).associateBy { it.cardId }
            // Credit other words first so completion sees their new learned states.
            sharedContextUpdatedCards = sharedContextCreditedCardIds.sortedBy { it == answeredCard.id }.mapNotNull { cardId ->
                val previous = phraseBaseStates[cardId] ?: storedStates[cardId]
                    ?: return@mapNotNull null
                val prepared = prepareConsolidation(previous)
                val credited = if (exerciseType == ExerciseType.SENTENCE_TRANSLATION) scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(prepared,exerciseType,true), true, now)
                else scheduler.answerSharedPhraseWord(prepared, now) { active ->
                    if (cardId == answeredCard.id) answerIndividual(scheduler,active,true,now,exerciseType)
                    else scheduler.answer(scheduler.prepareExerciseAnswer(active, exerciseType, true,
                        closeDebt = exerciseType !in active.exerciseDebts || debtCanClose(active.cardId, exerciseType, now)), true, now)
                }
                val result = if (cardId == answeredCard.id) credited.copy(reviewFirstPending = false) else credited
                saveScheduledCards(listOf(result))
                result
            }
            hintedStates[answeredCard.id]
                ?: sharedContextUpdatedCards.firstOrNull { it.cardId == answeredCard.id }
                ?: previousStates.getValue(answeredCard.id)
        }
        else -> hintedStates[answeredCard.id] ?: calculateCardAnswer(scheduler,phraseBaseStates.getValue(answeredCard.id), ok, now, exerciseType,
            if(neutralWriting) -1 else correctCredit, if(isWordDrill) CardAnswerMode.EXTRA_SERIES else CardAnswerMode.ORDINARY)
    }
    val nextStates = (if (sharedContextPhraseCredit) {
        statesWithConfusion + admitted + timerUpdates + sharedContextUpdatedCards.associateBy { it.cardId }
    } else statesWithConfusion + admitted + timerUpdates + (updated.cardId to updated)) + hintedStates
    saveScheduledCards(
        when {
            sharedContextPhraseCredit || updated.cardId in hintedStates -> emptyList()
            else -> listOf(updated)
        },
    )
    if (!ok && updated.cardId !in hintedCardIds && exerciseType in updated.exerciseDebts) question.phrase?.let { recordDebtPhrase(answeredCard,exerciseType,it.content) }
    if (!neutralWriting && !exerciseType.isSequential) {
        val written = question.writingHanzi
        val snapshot = if (exerciseType == ExerciseType.WRITE_HANZI && written != null && writingStrokeCount != null)
            history.copy(progress = writingHistoryProgress(written, writingStrokeCount)) else history
        if (sharedContextPhraseCredit) {
            val attemptKey = phraseRecognitionKey
            sharedContextCreditedCardIds.sortedBy { it != answeredCard.id }.forEach { cardId ->
                recordAnswer(cardId, true, correctCredit, exerciseType.name, attemptKey, history = snapshot)
            }
        } else if (answeredCard.id !in hintedCardIds) recordAnswer(answeredCard.id, ok, correctCredit, exerciseType.name, history = snapshot)
        hintedCardIds.forEach { cardId ->
            recordAnswer(cardId, false, exerciseType = exerciseType.name, answeredAt = now, history = snapshot)
        }
        invalidateHistory.addAll(sharedContextCreditedCardIds + answeredCard.id)
        if (exerciseType.descriptor.contextual) question.phrase?.id?.let { phraseId ->
            if (exerciseType == ExerciseType.SENTENCE_TRANSLATION) {
                val successAt = recordSentenceTranslationAnswer(phraseId, ok)
                if (ok) translationSuccessAt = successAt
            } else recordPhraseAnswer(phraseId, ok)
        }
    }
    if (exerciseType.isSequential) question.phrase?.let { recordPhraseAnswer(it.id, !sequentialErrors) }
    if (groupedDebtEvent(exerciseType)) {
        val successful = when {
            exerciseType.isSequential -> sequentialSuccessfulIds
            ok -> (sharedContextCreditedCardIds.toSet().ifEmpty { setOf(answeredCard.id) } - hintedCardIds)
            else -> emptySet()
        }
        if (successful.isNotEmpty()) recordDebtScenarioSuccess(successful)
    }
    RecordedTrainingAnswer(nextStates, updated, invalidatedHistory = invalidateHistory,
        keyboardGapCount = keyboardGapCount, initializeKeyboardGaps = initializeKeyboardGaps,
        assemblyCompleted = assemblyCompleted, translationSuccessAt = translationSuccessAt,
        sharedActiveCardFinished = sharedContextPhraseCredit &&
            sharedContextUpdatedCards.any { it.cardId in activeIds && it.status != CardStatus.LEARNING })
}

internal fun HanziDatabase.updateOrdinaryRetriesAfterAnswer(answer: TrainingAnswer) {
    val queue = loadDeferredDrillQueue()
    if (queue.ordinary.isEmpty()) return
    val retryStates = getScheduledCardsByIds(queue.ordinary.map { it.cardId })
    val learned = learnedMatchingWordIds(retryStates, answer.now)
    val next = if (answer.exerciseType.isSequential)
        queue.copy(ordinary = queue.ordinary.filterNot { it.cardId in learned })
    else queue.afterOrdinaryAnswer(answer.question.card.id, answer.exerciseType,
        answer.ok && !answer.neutralWriting && !answer.skippedWriting, learned, allowEarly = answer.activeIds.size == 1)
    saveDeferredDrillQueue(next)
}

/** Same transition for a stored answer and its read-only header projection. Callers own the transaction. */
internal fun HanziDatabase.calculateCardAnswer(scheduler: CardScheduler, card: ScheduledCard, correct: Boolean,
    now: Long, type: ExerciseType, credit: Int = 1, mode: CardAnswerMode = CardAnswerMode.ORDINARY,
    individual: Boolean = true): ScheduledCard = pauseDifficultAfterError(card,when (cardAnswerRoute(mode,card,type,correct,credit,now,individual)) {
    CardAnswerRoute.INDIVIDUAL -> answerIndividual(scheduler,card,correct,now,type,credit)
    CardAnswerRoute.MATCHING -> scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(card,type,correct,
        closeDebt = type !in card.exerciseDebts || debtCanClose(card.cardId, type, now)),correct,now)
    CardAnswerRoute.PREPARED_MATCHING -> scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(prepareConsolidation(card),type,correct,
        closeDebt = type !in card.exerciseDebts || debtCanClose(card.cardId, type, now)),correct,now)
    CardAnswerRoute.VOLUNTARY -> scheduler.answerVoluntaryReview(scheduler.prepareExerciseAnswer(card,type,correct,
        closeDebt = type !in card.exerciseDebts || debtCanClose(card.cardId, type, now)),correct,now)
    CardAnswerRoute.HINT -> writingHintResult(card).withExerciseFailure(ExerciseType.WRITE_HANZI)
    CardAnswerRoute.UNCHANGED -> card
    CardAnswerRoute.CLEAR_FIRST_REVIEW -> scheduler.prepareExerciseAnswer(card,type,correct,
        closeDebt = type !in card.exerciseDebts || debtCanClose(card.cardId, type, now)).copy(reviewFirstPending=false)
},now)

/** Record each failed pair once; sequence steps and both matching boards share the correction policy. */
internal fun HanziDatabase.recordPairWithCorrections(left: Long, right: Long, scheduler: CardScheduler, now: Long,
    session: TrainingSession? = null, allowLearned: Boolean = false,
    type: ExerciseType = ExerciseType.WORD_MATCH, ordinaryRetries: Boolean = false,
    previouslyLearned: Set<Long> = emptySet(), history: ExerciseHistoryContext? = null,
    closeStepDebt: Boolean = true): List<ScheduledCard> = withAnswerTransaction {
    val updated = recordWordMatchingPair(left,right,scheduler,now,session,allowLearned,type,previouslyLearned,history,closeStepDebt)
    // The durable per-type debt scenario now replaces the old immediate retry queues.
    updated
}

/** Commit an individual debt exercise without advancing the parent session. */
internal fun HanziDatabase.recordPostMatchDebtAnswer(question: TrainingQuestion, correct: Boolean,
    scheduler: CardScheduler, now: Long, credit: Int = 1, writingStrokeCount: Int? = null): ScheduledCard =
    withAnswerTransaction {
        clearPendingCardFailure()
        val cardId = question.card.id
        val old = getScheduledCardsByIds(listOf(cardId)).single()
        question.writingHanzi?.let { glyph ->
            writingStrokeCount?.let { recordWritingResult(cardId, glyph, it, correct && credit > 0) }
        }
        val updated = calculateCardAnswer(scheduler, old, correct, now, question.type, credit, mode = CardAnswerMode.CORRECTION)
        saveScheduledCards(listOf(updated))
        recordToneProgress(question.card, question.toneSyllableIndex, question.toneGridLevel, correct, now)
        if (question.type != ExerciseType.WRITE_HANZI || credit != -1) {
            val context = question.historyContext()
            val glyph = question.writingHanzi
            val history = if (glyph != null && writingStrokeCount != null)
                context.copy(progress = writingHistoryProgress(glyph, writingStrokeCount)) else context
            recordAnswer(cardId, correct, exerciseType = question.type.name, answeredAt = now, history = history)
        }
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
    getCardsByIds(listOf(card.cardId)).firstOrNull()?.let { cardRow ->
        if (writingHanzi != null) recordGuidedWritingCharacter(cardRow, writingHanzi)
        recordFailedWritingCharacter(cardRow, null)
    }
    saveDeferredDrillQueue(loadDeferredDrillQueue().finishCorrection(card.cardId))
    changed
}

/** Commit the word and its independent glyph progress together, once per completed word. */
internal fun HanziDatabase.recordDrawnPhraseWord(cardId: Long, successfulGlyphs: List<Pair<String, Int>>,
    hints: Int, scheduler: CardScheduler, config: SchedulerConfig, now: Long,
    previouslyLearned: Set<Long>, history: ExerciseHistoryContext? = null): Triple<ScheduledCard, MatchingBalanceEvent, Set<Long>> = withAnswerTransaction {
    val before = getScheduledCardsByIds(listOf(cardId)).single()
    val learned = learnedMatchingWordIds(listOf(before), now)
    val protected = previouslyLearned + learned
    successfulGlyphs.forEach { (hanzi, strokes) -> recordWritingResult(cardId, hanzi, strokes, true) }
    val prepared = prepareConsolidation(before)
    val mastery = cardMastery(cardId, ExerciseType.SENTENCE_WRITING to (hints == 0))
    val withDebt = scheduler.prepareExerciseAnswer(prepared, ExerciseType.SENTENCE_WRITING, hints == 0, closeDebt = false)
    val answered = if (before.difficultUntil > now) before else pauseDifficultAfterError(before,scheduler.answerDrawnPhraseWord(withDebt.copy(masteryComplete = mastery.complete,
        practicePending = !mastery.complete || !prepared.writingComplete), hints, now, cardId in protected),now)
    val updated = if (hints == 0) scheduler.completeExerciseDebt(answered, ExerciseType.SENTENCE_WRITING, now) else answered
    saveScheduledCards(listOf(updated))
    if (hints > 0 && ExerciseType.SENTENCE_WRITING in updated.exerciseDebts) {
        history?.phrase?.let { phrase ->
            getCardsByIds(listOf(cardId)).firstOrNull()?.let { recordDebtPhrase(it, ExerciseType.SENTENCE_WRITING, phrase.content) }
        }
    }
    recordAnswer(cardId, hints == 0, exerciseType = ExerciseType.SENTENCE_WRITING.name, history = history)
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
