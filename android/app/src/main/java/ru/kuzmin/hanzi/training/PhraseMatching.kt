package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

data class PhraseMatchingQueue(val wordIds: List<Long>, val remainingIds: List<Long> = wordIds,
    val shownIds: List<Long> = wordIds.filter { it !in remainingIds },
    val requiredIds: List<Long> = wordIds,
    /** null before the field's drill, empty after its last answer. */
    val drillRemainingIds: List<Long>? = null,
    val drillTotal: Int? = null,
    val sourceWords: Set<String>? = null) {
    fun valid() = wordIds.isNotEmpty() && wordIds.distinct() == wordIds &&
        remainingIds.distinct() == remainingIds && remainingIds.all { it in wordIds } &&
        shownIds.distinct() == shownIds && remainingIds.none { it in shownIds } && requiredIds.all { it in wordIds }
    fun start(board: WordMatchingBoard, cards: List<HanziCard> = emptyList()): PhraseMatchingQueue {
        return copy(remainingIds = remainingIds - board.wordOrder.toSet(),
            shownIds = (shownIds + board.wordOrder).distinct()).withoutShownAliases(cards)
    }

    fun withoutShownAliases(cards: List<HanziCard>): PhraseMatchingQueue {
        val byId = cards.associateBy { it.id }
        val shownWords = shownIds.mapNotNull(byId::get).map(::phraseMatchingWordKey).toSet()
        val next = remainingIds.filter { byId[it]?.let(::phraseMatchingWordKey) !in shownWords }
        return copy(remainingIds = next, shownIds = (shownIds + (remainingIds - next.toSet())).distinct())
    }

    fun remap(mapId: (Long) -> Long?): PhraseMatchingQueue? {
        val shown = shownIds.mapNotNull(mapId).distinct()
        return PhraseMatchingQueue(wordIds.mapNotNull(mapId).distinct(),
            remainingIds.mapNotNull(mapId).distinct().filter { it !in shown }, shown,
            requiredIds.mapNotNull(mapId).distinct(), drillRemainingIds?.mapNotNull(mapId),drillTotal,sourceWords).takeIf { it.valid() }
    }
}

fun phraseMatchingWordKey(card: HanziCard) = card.hanzi.trim().replace(Regex("\\d+$"), "")

fun phraseWordsLearned(ids: Collection<Long>, states: Collection<ScheduledCard>, now: Long): Boolean =
    ids.isNotEmpty() && learnedMatchingWordIds(states, now).containsAll(ids)

/** Only the new-phrase session replaces a chain whose actual words are already learned. */
fun skipNewPhraseChain(isNewPhrases: Boolean, ids: Collection<Long>, states: Collection<ScheduledCard>, now: Long): Boolean =
    isNewPhrases && phraseWordsLearned(ids, states, now)

/** Shared-word credit may complete several queued phrases, not just the answered one. */
fun remainingNewPhraseIds(queue: List<Long>, assembledIds: Set<Long>, wordsByPhrase: Map<Long, List<Long>>,
    states: Collection<ScheduledCard>, now: Long, skipWithLearnedWords: Boolean = false): List<Long> {
    val learnedWords = learnedMatchingWordIds(states, now)
    return queue.filter { id ->
        val words = wordsByPhrase[id].orEmpty()
        (!skipWithLearnedWords && id !in assembledIds) || words.isEmpty() || !learnedWords.containsAll(words)
    }
}

/** Learned words are omitted, including shown distractors, regardless of answer streak. */
fun phraseMatchingRequiredCards(cards: List<HanziCard>, learnedIds: Set<Long>): List<HanziCard> =
    cards.filterNot { it.id in learnedIds }

/** Reserve both planned and previously shown words, including aliases with different IDs. */
fun unusedPhraseMatchingFillers(candidates: List<HanziCard>, reserved: List<HanziCard>): List<HanziCard> {
    val reservedWords = reserved.map(::phraseMatchingWordKey).toSet()
    return candidates.filter { phraseMatchingWordKey(it) !in reservedWords }.distinctBy(::phraseMatchingWordKey)
}

/** Never enrol new fillers while any introduced word still needs learning or a due review. */
fun orderedPhraseMatchingFillers(states: Collection<ScheduledCard>, eligible: Set<Long>, localIds: Set<Long>,
    lastSeen: Map<Long, Long>, seenThisTraining: Set<Long> = emptySet(), now: Long = 0): List<Long> {
    val distinct = states.distinctBy { it.cardId }
    val age = compareBy<ScheduledCard> { it.cardId in seenThisTraining }
        .thenBy { lastSeen[it.cardId] ?: 0L }.thenBy { it.cardId }
    val active = distinct.filter { it.status == CardStatus.LEARNING || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }
    val ordinary = active.filter { it.cardId in eligible }
        .sortedWith(compareBy<ScheduledCard> { it.cardId !in localIds }.then(age))
    val old = active.filter { it.cardId !in eligible }.sortedWith(age)
    val new = if (active.isEmpty()) distinct.filter { it.status == CardStatus.NEW }
        .sortedWith(compareBy<ScheduledCard> { it.cardId !in localIds }.then(age)) else emptyList()
    val learned = distinct.filter { it.status == CardStatus.MASTERED || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now }
        .sortedWith(compareBy<ScheduledCard> { it.cardId !in localIds }.then(age))
    return (ordinary + old + new + learned).map { it.cardId }
}

/** Use the same admission order as a dictionary stack. */
fun postMatchingDrillIds(states: Collection<ScheduledCard>, excludedIds: Set<Long>, localIds: Set<Long>,
    dictionaryRanks: Map<Long, Int>, count: Int, now: Long, scheduler: CardScheduler = CardScheduler()): List<Long> {
    val pool = scheduler.localAdmissionOrder(states, localIds, dictionaryRanks, now, excludedIds = excludedIds)
    return if (pool.isEmpty()) emptyList() else List(count.coerceAtLeast(0)) { pool[it % pool.size].cardId }
}

/** Preserve the remaining exercise count when a repeated card graduates during the drill. */
fun remainingWordDrillIds(planned: List<Long>, activeIds: Collection<Long>): List<Long> {
    val active = activeIds.distinct()
    if (active.isEmpty()) return emptyList()
    val remaining = planned.filter { it in active }
    return remaining + List(planned.size - remaining.size) { active[it % active.size] }
}

/** A completed pair stays visible even when its card leaves the active stack. */
fun phraseMatchingContent(phraseCards: List<HanziCard>, stackCards: List<HanziCard>,
    remainingIds: Collection<Long>, fillerIds: Collection<Long>, board: WordMatchingBoard?): List<HanziCard> {
    val boardIds = board?.wordOrder.orEmpty().toSet()
    return (phraseCards + stackCards.filter { it.id in fillerIds || it.id in boardIds })
        .distinctBy { it.id }
        .filter { it.id in remainingIds || it.id in fillerIds || it.id in boardIds }
}

/** Local active words take priority over the general active pool; never enrol new words. */
fun phraseMatchingFillerIds(states: Collection<ScheduledCard>, phraseIds: Collection<Long>,
    localIds: Set<Long>, stackIds: Collection<Long>): List<Long> = states
    .distinctBy { it.cardId }
    .filter { it.status == CardStatus.LEARNING && it.cardId !in phraseIds }
    .sortedWith(compareBy<ScheduledCard> { it.cardId !in localIds }
        .thenBy { it.cardId !in stackIds }.thenBy { it.enqueuedAt }.thenBy { it.cardId })
    .map { it.cardId }

private fun matchingCardsConflict(first: HanziCard, second: HanziCard) =
    phraseMatchingWordKey(first) == phraseMatchingWordKey(second) ||
        matchingGlossesOverlap(first.translation, second.translation)

/** Add padding once, distribute it evenly across fields, then shuffle each field. */
fun balancedPhraseMatchingCards(required: List<HanziCard>, fillers: List<HanziCard>,
    random: Random = Random.Default): List<HanziCard> = balancedPhraseMatchingCards(required,fillers,random,WORD_MATCHING_PAIR_COUNT)

fun balancedPhraseMatchingCards(required: List<HanziCard>, fillers: List<HanziCard>,
    random: Random = Random.Default, pairCount: Int): List<HanziCard> {
    val words = required.distinctBy(::phraseMatchingWordKey)
    if (words.isEmpty()) return emptyList()
    val fieldCount = (words.size + pairCount - 1) / pairCount
    val padding = mutableListOf<HanziCard>()
    val missing = fieldCount * pairCount - words.size
    fillers.distinctBy { it.id }.forEach { card ->
        if (padding.size < missing && card.id !in words.map { it.id } && card.translation.isNotBlank() &&
            (words + padding).none { matchingCardsConflict(it, card) }) padding += card
    }
    val fields = List(fieldCount) { mutableListOf<HanziCard>() }
    val order = fields.indices.shuffled(random)
    padding.shuffled(random).forEachIndexed { index, card -> fields[order[index % fieldCount]] += card }
    val shuffledWords = words.shuffled(random).iterator()
    fields.forEach { field -> while (field.size < pairCount && shuffledWords.hasNext()) field += shuffledWords.next() }
    return fields.flatMap { it.shuffled(random) }
}

/** Deferred words are retained in the queue, rather than discarded as ambiguous. */
fun phraseMatchingCandidates(required: List<HanziCard>, fillers: List<HanziCard>, limit: Int = WORD_MATCHING_PAIR_COUNT): List<HanziCard> {
    val chosen = mutableListOf<HanziCard>()
    (required + fillers).distinctBy { it.id }.forEach { card ->
        if (chosen.size < limit && card.hanzi.trim().let { it.isNotEmpty() && !it.all(Char::isDigit) } &&
            card.translation.isNotBlank() && chosen.none { matchingCardsConflict(it, card) }) chosen += card
    }
    return if (required.isNotEmpty() && chosen.none { c -> required.any { it.id == c.id } }) emptyList() else chosen
}

/** A correct shared phrase answer must not start a review before the timer expires. */
fun CardScheduler.answerSharedPhraseWord(
    card: ScheduledCard, now: Long, answerActive: (ScheduledCard) -> ScheduledCard,
): ScheduledCard = if (card.difficultUntil > now || card.status == CardStatus.MASTERED ||
    card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now) card
else answerActive(beginCycle(card))

/** Extra recognition of a learned word is not a new scheduled review cycle. */
fun CardScheduler.answerPhraseMatching(card: ScheduledCard, correct: Boolean, now: Long): ScheduledCard {
    if (correct && (card.status == CardStatus.MASTERED ||
            card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now)) {
        return card.withAnnualReview(now).copy(totalPresentations = card.totalPresentations + 1,
            totalCorrect = card.totalCorrect + 1, globalCorrectStreak = card.globalCorrectStreak + 1)
    }
    val active = when (card.status) {
        CardStatus.LEARNING -> card
        CardStatus.NEW -> beginCycle(card)
        CardStatus.REVIEW_WAITING, CardStatus.MASTERED -> if (correct) beginCycle(card) else
            card.withAnnualReview(now).copy(status = CardStatus.LEARNING, cycleCorrect = 0, cycleErrors = 0,
                nextReviewAt = 0, learningOrigin = LearningOrigin.REVIEW,
                reviewFirstPending = card.reviewFirstPending || card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt <= now)
    }
    return answer(active, correct, now)
}
