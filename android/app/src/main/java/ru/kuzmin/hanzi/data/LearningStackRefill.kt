package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Called only after persisted answers. Refill with the same priorities as initial selection. */
fun HanziDatabase.replenishLearningStackAfterAnswer(
    before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, config: SchedulerConfig,
    firstHskLevel: Int, learningUserSetId: Long?, localSetId: Long?, now: Long,
    currentActiveIds: Set<Long>?=null,
): List<ScheduledCard> {
    if (!newlyLearnedCards(before, after, now)) return emptyList()
    val localIds = localSetId?.let(::getSetCardIds)
    val extraIds = loadDeferredDrillQueue().stackFailures + currentActiveIds.orEmpty()
    val validExtraIds = getCardsByIds(extraIds.distinct()).filter { card ->
        card.hanzi.trim().let { it.isNotEmpty() && !it.all(Char::isDigit) }
    }.mapTo(hashSetOf()) { it.id }
    val failed = getScheduledCardsByIds(loadDeferredDrillQueue().stackFailures.filter { it in validExtraIds })
        .filter { it.status==CardStatus.LEARNING && it.difficultUntil<=now }
    val storedBase = if (localSetId != null) getLocalScheduledTrainingCards(localSetId)
        else getScheduledTrainingCards(firstHskLevel, learningUserSetId)
    val activeOutside = currentActiveIds?.let { ids ->
        val known = storedBase.mapTo(hashSetOf()) { it.cardId }
        getScheduledCardsByIds(ids.filter { it in validExtraIds && it !in known }).filter { it.status==CardStatus.LEARNING }
    }.orEmpty()
    val existing = (storedBase+activeOutside+failed).distinctBy { it.cardId }
    val actualIds=if(localSetId!=null) null else (currentActiveIds ?: dbStackIds()).plus(failed.map { it.cardId })
    val localActiveIds = currentActiveIds.orEmpty() + failed.map { it.cardId }
    val active = existing.filter { it.status == CardStatus.LEARNING && it.difficultUntil <= now &&
        (if (actualIds != null) it.cardId in actualIds else it.cardId in localIds.orEmpty() || it.cardId in localActiveIds) }
    if (active.size >= config.workingStackSize) return emptyList()
    val stored = (existing + curriculumUnstudiedCards()).distinctBy { it.cardId }
    if (stored.none {
        it.status == CardStatus.NEW || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt<=now ||
            localIds != null && it.status == CardStatus.LEARNING && it.cardId !in localIds && it.cardId !in localActiveIds ||
            it.status==CardStatus.LEARNING && it.difficultUntil in 1..now || actualIds!=null && it.status==CardStatus.LEARNING && it.difficultUntil<=now && it.cardId !in actualIds
    }) return emptyList()
    val priority = if(stored.none { it.status==CardStatus.NEW || it.status==CardStatus.LEARNING &&
        (it.learningOrigin==LearningOrigin.NEW || it.learningOrigin==LearningOrigin.NONE && it.reviewIntervalMillis<=0 && it.successfulReviewCycles==0)
    }) emptyMap() else if (localSetId != null) getLocalPhraseNewCardPriorities(
        localSetId, firstHskLevel, stored, active.mapTo(hashSetOf()) { it.cardId },
    ) else getTrainingCards(firstHskLevel, learningUserSetId = learningUserSetId)
        .mapIndexed { index, card -> card.id to index }.toMap()
    val scheduler = CardScheduler(config)
    val ranks = curriculumCardRanks()
    val next = if (localIds != null) scheduler.buildLocalWorkingStack(stored, localIds, now, localActiveIds, priority, ranks)
        else scheduler.buildWorkingStack(stored, now, priority, reviewCardPriority=curriculumReviewRanks(now),
            currentActiveIds=actualIds, newDictionaryRanks=ranks)
    val activeCardIds = active.mapTo(hashSetOf()) { it.cardId }
    val introduced = next.filterNot { it.cardId in activeCardIds }
    saveScheduledCards(introduced)
    return introduced
}

private fun HanziDatabase.dbStackIds(): Set<Long> = getTrainingSession()?.activeCardIds.orEmpty().toSet()

/** Call inside the answer transaction. Merely rendering a phrase never starts a word's cycle. */
internal fun HanziDatabase.admitAnsweredPhraseWords(
    ids: Collection<Long>, scheduler: CardScheduler, now: Long,
): Map<Long, ScheduledCard> {
    val admitted = getScheduledCardsByIds(ids).filter { it.status == CardStatus.NEW }
        .map { scheduler.beginCycle(it).copy(enqueuedAt = now) }
    if (admitted.isNotEmpty()) saveScheduledCards(admitted)
    return admitted.associateBy { it.cardId }
}

internal fun HanziDatabase.newPhraseGapCardIds(question: TrainingQuestion): List<Long> {
    if (question.type != ExerciseType.SENTENCE_ORDER && question.type != ExerciseType.KEYBOARD_PHRASE) return emptyList()
    val phrase = question.phrase ?: return emptyList()
    val words = question.sentenceOrderTask?.missingWords ?: return emptyList()
    val linked = getCardsByIds(getSentenceOrderCreditedCardIds(phrase.id, words))
    val states = getScheduledCardsByIds(linked.map { it.id }).associateBy { it.cardId }
    return linked.groupBy(::phraseMatchingWordKey).values.mapNotNull { cards ->
        val selected = cards.firstOrNull { it.id == question.card.id }
            ?: cards.firstOrNull { states[it.id]?.status?.let { status -> status != CardStatus.NEW } == true }
            ?: cards.first()
        selected.id.takeIf { states[it]?.status == CardStatus.NEW }
    }
}

/** Called once only after the entire Chinese assembly succeeds without errors. */
internal fun HanziDatabase.recordCleanPhraseRecognition(question: TrainingQuestion, config: SchedulerConfig,
    now: Long, attemptKey: String, activeIds: Set<Long> = emptySet(),
    history: ExerciseHistoryContext? = null): Map<Long,ScheduledCard> {
    val phrase = question.phrase ?: return emptyMap()
    if (question.type!=ExerciseType.SENTENCE_ORDER && !question.type.isSequential) return emptyMap()
    val task = question.sentenceOrderTask
    val actualIds = if (question.type.isSequential) question.sequentialSteps.map { it.target.id }
        else getSentenceOrderCreditedCardIds(phrase.id,task?.words.orEmpty().toSet())
    val options = if (question.type.isSequential) question.sequentialSteps.flatMap { it.options }
        else (task?.tokens.orEmpty().map { it.substringAfter('|') }.toSet()-task?.words.orEmpty().toSet())
            .flatMap(::findCardsByHanzi)
    val states = getScheduledCardsByIds((actualIds+options.map { it.id }).distinct()).associateBy { it.cardId }
    val distractors = options.filter { it.id !in actualIds && states[it.id]?.status!=CardStatus.NEW }
        .sortedBy { it.id !in activeIds }.distinctBy { cardHanziKey(it.hanzi) }.mapTo(hashSetOf()) { it.id }
    val changed = states.filterKeys { it in actualIds || it in distractors }.mapNotNull { (id,before) ->
        val after = if(id in distractors) phraseDistractorSuccess(before,config,now) else before.refreshLearnedTimer(now)
        if(after==before) null else {
            saveScheduledCards(listOf(after))
            if(id in distractors && after.totalCorrect>before.totalCorrect)
                recordAnswer(id,true,exerciseType=question.type.name,attemptKey=attemptKey,history=history ?: ExerciseHistoryContext(phrase))
            id to after
        }
    }.toMap()
    return changed
}
