package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Stack first, then the same dictionary ranks and weighted FIFO as review replenishment. */
internal fun HanziDatabase.matchingReviewCards(stackIds: Collection<Long>, now: Long,
    localSetId: Long? = null, language: String = getApplicationLanguage().code): List<HanziCard> {
    val states = if(localSetId==null) getScheduledTrainingCards(1) else getLocalScheduledTrainingCards(localSetId)
    val stack=stackIds.toSet()
    val local=localSetId?.let(::getSetCardIds).orEmpty()
    val ranks=curriculumReviewRanks(now)
    val required = getTrainingSettings()?.wordCorrectAnswersRequired ?: 5
    val starting = getTrainingSettings()?.reviewStartingCorrectAnswers ?: 3
    fun eligible(card: ScheduledCard) = (matchingCycleCorrectCounts(listOf(card),required,now,starting)[card.cardId] ?: 0) < 5
    val reviews=states.filter { it.cardId !in stack && it.difficultUntil==0L && eligible(it) && (
        it.status==CardStatus.REVIEW_WAITING && it.nextReviewAt<=now ||
        it.status==CardStatus.LEARNING && (it.learningOrigin==LearningOrigin.REVIEW ||
            it.learningOrigin==LearningOrigin.NONE && (it.reviewIntervalMillis>0 || it.successfulReviewCycles>0))) }
    val scheduler=CardScheduler()
    val ordered=reviews.groupBy { if(localSetId!=null && it.cardId in local) -1 else ranks[it.cardId] ?: Int.MAX_VALUE }
        .toSortedMap().values.flatMap { scheduler.reviewQueueOrder(it) }
    val active=getScheduledCardsByIds(stackIds).filter { it.difficultUntil==0L && eligible(it) &&
        (it.status==CardStatus.LEARNING || it.status==CardStatus.REVIEW_WAITING && it.nextReviewAt<=now) }
        .mapTo(hashSetOf()) { it.cardId }
    val ids=stackIds.filter { it in active }+ordered.map { it.cardId }
    val cards=getCardsByIds(ids,language).associateBy { it.id }
    return ids.distinct().mapNotNull(cards::get)
}

internal fun HanziDatabase.addMatchingDistractors(board: WordMatchingBoard, cards: List<HanziCard>,
    pinyinMode: Boolean, count: Int, allowReviewFillers: Boolean = true): WordMatchingBoard {
    if(board.leftLayout.isNotEmpty()) return board
    val requested = count.coerceIn(1,MAX_MATCHING_DISTRACTOR_PAIRS)
    val targetCount=matchingTargetPairCount(requested)
    val learned = mutableSetOf<Long>()
    val paused = mutableSetOf<Long>()
    readableDatabase.rawQuery("""
        SELECT card_id, status, difficult_until FROM card_scheduler
        WHERE difficult_until > 0 OR status = 'MASTERED'
           OR (status = 'REVIEW_WAITING' AND next_review_at > ?)
    """.trimIndent(), arrayOf(consolidationNow().toString())).use { cursor ->
        while(cursor.moveToNext()) {
            val id=cursor.getLong(0)
            if(cursor.getLong(2)>0) paused += id
            else learned += id
        }
    }
    val language = getApplicationLanguage().code
    val schedules=getScheduledCardsByIds(cards.map { it.id }).associateBy { it.cardId }
    val required = getTrainingSettings()?.wordCorrectAnswersRequired ?: 5
    val starting = getTrainingSettings()?.reviewStartingCorrectAnswers ?: 3
    val counts = matchingCycleCorrectCounts(getScheduledCardsByIds(board.wordOrder),required,consolidationNow(),starting)
    if (board.wordOrder.any { (counts[it] ?: 0) >= 5 }) return board
    val introduced=cards.filter { it.id in board.wordOrder || schedules[it.id]?.let { s ->
        s.status!=CardStatus.NEW && s.difficultUntil==0L } == true }
    val queued=matchingReviewCards(introduced.map { it.id },consolidationNow(),language=language)
    val eligibleDecoyIds = schedules.values.filter { it.status == CardStatus.LEARNING && it.cycleCorrect < 5 && it.difficultUntil == 0L }
        .map { it.cardId }
    val type = if (pinyinMode) ExerciseType.WORD_PINYIN_MATCH else ExerciseType.WORD_MATCH
    val recent = recentMatchingTypesByCard(board.wordOrder + introduced.map { it.id } + eligibleDecoyIds + queued.map { it.id })
    fun fresh(id: Long) = type !in recent[id].orEmpty()
    if (board.wordOrder.any { !fresh(it) }) return board
    val decoys = matchingSelectionCards((getCardsByIds(eligibleDecoyIds,language) + queued)
        .distinctBy { it.id }.filter { fresh(it.id) }.shuffled(),pinyinMode)
    fun build(pool: List<HanziCard>): WordMatchingBoard? {
        val choices=matchingSelectionCards(pool.distinctBy { it.id }
            .filter { fresh(it.id) && (it.id !in paused || it.id in board.wordOrder) },pinyinMode)
        val base=fillWordMatchingBoard(board,choices,pairCount=targetCount) ?: return null
        val trueCards=choices.filter { it.id in base.wordOrder }
        return base.withDistractors(trueCards+decoys,requested).takeIf { it.leftOrder.size==WORD_MATCHING_PAIR_COUNT && it.distractorCount==requested }
    }
    build(introduced)?.let { return it }
    if(board.wordOrder.size==targetCount) return board
    if (allowReviewFillers) build(queued)?.let { return it }
    return board
}
