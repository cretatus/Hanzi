package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.ExerciseType
import java.text.Normalizer
import kotlin.random.Random

const val WORD_MATCHING_PAIR_COUNT = 8
const val MAX_MATCHING_DISTRACTOR_PAIRS = 7
fun matchingTargetPairCount(distractors: Int) = WORD_MATCHING_PAIR_COUNT - distractors.coerceIn(0,MAX_MATCHING_DISTRACTOR_PAIRS)

/** Reveal the matching value for each leftover left-side word, without changing the saved board. */
fun matchingDisplayedRightId(board: WordMatchingBoard, row: Int): Long {
    val left = board.leftOrder[row]
    return if (board.complete && left !in board.matched) left else board.rightOrder[row]
}

data class MatchingBalanceEvent(val left: Long, val right: Long, val leftLost: Int = 0, val rightLost: Int = 0,
    val correct: Boolean = left == right, val correctCredit: Int = 1) {
    val change get() = if (correct) correctCredit else -leftLost - rightLost
}

data class WordMatchingBoard(
    val wordOrder: List<Long>,
    val translationOrder: List<Long>,
    val matched: Set<Long> = emptySet(),
    val balanceEvents: List<MatchingBalanceEvent> = emptyList(),
    val balanceHistoryIncomplete: Boolean = false,
    val leftLayout: List<Long> = emptyList(),
    val rightLayout: List<Long> = emptyList(),
) {
    val leftOrder get() = if(leftLayout.isEmpty()) wordOrder else matched.toList() + leftLayout.filterNot { it in matched }
    val rightOrder get() = if(rightLayout.isEmpty()) translationOrder else matched.toList() + rightLayout.filterNot { it in matched }
    val displayIds get() = (leftOrder + rightOrder).distinct()
    val distractorCount get() = leftOrder.size - wordOrder.size
    val balance get() = balanceEvents.sumOf { it.change }
    val complete get() = wordOrder.all { it in matched }
    fun accepts(left: Long, right: Long) = !complete && left in leftOrder && right in rightOrder && left !in matched && right !in matched
    fun answer(left: Long, right: Long): WordMatchingBoard {
        require(accepts(left, right))
        if (left != right) return this
        val completed = matched + left
        val aligned = completed.toList()
        return copy(wordOrder = aligned + wordOrder.filterNot { it in completed },
            translationOrder = aligned + translationOrder.filterNot { it in completed }, matched = completed)
    }
    fun answerWithBalance(left: Long, right: Long, counts: Map<Long, Int>, learned: Set<Long> = emptySet(),
        reviewStartingCorrectAnswers: Int = 3): WordMatchingBoard {
        val event = if (left == right) MatchingBalanceEvent(left, right) else MatchingBalanceEvent(
            left, right, matchingErrorLoss(counts[left] ?: 0,left in learned,reviewStartingCorrectAnswers),
            matchingErrorLoss(counts[right] ?: 0,right in learned,reviewStartingCorrectAnswers))
        return answer(left, right).let { it.copy(balanceEvents = balanceEvents + event) }
    }
    fun remap(mapId: (Long) -> Long?): WordMatchingBoard? {
        fun ids(values: Collection<Long>) = values.mapNotNull(mapId)
        val events = balanceEvents.mapNotNull { event ->
            val left = mapId(event.left) ?: return@mapNotNull null
            val right = mapId(event.right) ?: return@mapNotNull null
            event.copy(left = left, right = right)
        }
        if (events.size != balanceEvents.size) return null
        return copy(wordOrder = ids(wordOrder), translationOrder = ids(translationOrder), matched = ids(matched).toSet(),
            balanceEvents = events, leftLayout=ids(leftLayout), rightLayout=ids(rightLayout)).takeIf { it.valid() && it.wordOrder.size == wordOrder.size && it.leftLayout.size==leftLayout.size && it.rightLayout.size==rightLayout.size }
    }
    fun valid() = wordOrder.size in 1..WORD_MATCHING_PAIR_COUNT && wordOrder.distinct().size == wordOrder.size &&
        wordOrder.toSet() == translationOrder.toSet() && translationOrder.distinct().size == wordOrder.size && matched.all { it in wordOrder } &&
        leftOrder.size == rightOrder.size && leftOrder.size in wordOrder.size..WORD_MATCHING_PAIR_COUNT &&
        leftOrder.distinct().size == leftOrder.size && rightOrder.distinct().size == rightOrder.size &&
        leftOrder.toSet().intersect(rightOrder.toSet()) == wordOrder.toSet() &&
        balanceEvents.all { it.left in leftOrder && it.right in rightOrder && it.leftLost >= 0 && it.rightLost >= 0 }
}

fun ExerciseType.isWordMatching() = descriptor.form == ExerciseForm.MATCHING

/** Reuse unambiguous matching selection with the written reading as the right side. */
fun matchingSelectionCards(cards: List<HanziCard>, pinyinMode: Boolean): List<HanziCard> =
    if (!pinyinMode) cards else cards.filter { it.pinyin.isNotBlank() }.map {
        it.copy(translation = matchingText(it.pinyin).replace(Regex("[\\s’'·-]+"), ""))
    }

fun learnedMatchingWordIds(states: Collection<ScheduledCard>, now: Long): Set<Long> = states.filter {
    it.status == CardStatus.MASTERED || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now
}.mapTo(mutableSetOf()) { it.cardId }

/** Only the current working stack may supply a standalone field. */
fun standaloneMatchingCards(cards: List<HanziCard>, states: Map<Long, ScheduledCard>,
    stackIds: Collection<Long>, eligibleIds: Set<Long>): List<HanziCard> {
    val stack = stackIds.toSet()
    return cards.filter { it.id in stack && it.id in eligibleIds && states[it.id]?.status == CardStatus.LEARNING }
}

/** Use the same eligible pool and ordering as the field builder, without a hypothetical anchor. */
fun standaloneMatchingAvailable(cards: List<HanziCard>, anchorId: Long, pinyinMode: Boolean): Boolean =
    standaloneMatchingAvailable(cards,anchorId,pinyinMode,WORD_MATCHING_PAIR_COUNT)

fun standaloneMatchingAvailable(cards: List<HanziCard>, anchorId: Long, pinyinMode: Boolean, pairCount: Int): Boolean {
    val candidates = wordMatchingCandidates(matchingSelectionCards(cards, pinyinMode), anchorId,
        limit=pairCount, preserveInputOrder = true)
    return candidates.size == pairCount && candidates.any { it.id == anchorId }
}

/** The scheduler clears cycleCorrect on graduation; keep the completed cycle visible. */
fun matchingCycleCorrectCounts(states: Collection<ScheduledCard>, required: Int, now: Long,
    reviewStartingCorrectAnswers: Int = minOf(3, (required - 1).coerceAtLeast(0))): Map<Long, Int> {
    val learned = learnedMatchingWordIds(states, now)
    return states.associate { it.cardId to when {
        it.cardId in learned -> required
        // A due review can appear in a phrase field before beginCycle is
        // persisted. Show the same starting credit that its first answer uses.
        it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now ->
            reviewStartingCorrectAnswers.coerceIn(0, (required - 1).coerceAtLeast(0))
        else -> it.cycleCorrect.coerceIn(0, (required - 1).coerceAtLeast(0))
    } }
}

private val matchingWhitespace=Regex("\\s+")
private val matchingParentheses=Regex("\\([^)]*\\)")
private val matchingSeparators=Regex("[;,/；]")
private val matchingNonLetters=Regex("[^\\p{L}\\p{N} ]")
private fun matchingText(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC).trim().lowercase()
    .replace('ё', 'е').replace(matchingWhitespace, " ")

internal data class MatchingGlossKey(val text: String,val senses: Set<String>)
internal fun matchingGlossKey(value: String): MatchingGlossKey {
    val normalized=matchingText(value)
    val senses=normalized.replace(matchingParentheses, "").split(matchingSeparators)
        .map { it.trim().replace(matchingNonLetters, "") }.filter { it.isNotBlank() }.toSet()
    return MatchingGlossKey(normalized,senses)
}
internal fun matchingGlossesOverlap(first: MatchingGlossKey,second: MatchingGlossKey): Boolean =
    first.text==second.text || first.senses.any { it in second.senses }

/** Conservative lexical overlap check; never replace a translation with an abbreviated gloss. */
fun matchingGlossesOverlap(first: String, second: String): Boolean {
    return matchingGlossesOverlap(matchingGlossKey(first),matchingGlossKey(second))
}

fun wordMatchingCandidates(cards: List<HanziCard>, anchorId: Long? = null, limit: Int = WORD_MATCHING_PAIR_COUNT, preserveInputOrder: Boolean = false): List<HanziCard> {
    val pool = cards.distinctBy { it.id }.filter { it.hanzi.isNotBlank() && !it.hanzi.trim().all(Char::isDigit) && it.translation.isNotBlank() }
    // Same written prompt with different readings/senses cannot be disambiguated on this board.
    val ambiguous = pool.groupBy { matchingText(it.hanzi).replace(Regex("\\d+$"), "") }.filterValues { it.size > 1 }.keys
    val result = mutableListOf<HanziCard>()
    val priority = pool.mapIndexed { index, card -> card.id to index }.toMap()
    pool.sortedWith(compareBy<HanziCard> { it.id != anchorId }.thenBy { if (preserveInputOrder) priority.getValue(it.id).toLong() else it.id }).forEach { card ->
        val word = matchingText(card.hanzi).replace(Regex("\\d+$"), "")
        if (word !in ambiguous && result.size < limit && result.none { matchingGlossesOverlap(it.translation, card.translation) }) result += card
    }
    return result
}

fun makeWordMatchingBoard(cards: List<HanziCard>, random: Random = Random.Default): WordMatchingBoard {
    require(cards.size in 1..WORD_MATCHING_PAIR_COUNT)
    val left = cards.map { it.id }.shuffled(random)
    var right = cards.map { it.id }.shuffled(random)
    if (right == left) right = right.drop(1) + right.first()
    return WordMatchingBoard(left, right)
}

/** Preserve already credited pairs when opening a smaller field from an older build. */
fun fillWordMatchingBoard(board: WordMatchingBoard, cards: List<HanziCard>, random: Random = Random.Default): WordMatchingBoard? =
    fillWordMatchingBoard(board,cards,random,WORD_MATCHING_PAIR_COUNT)

fun fillWordMatchingBoard(board: WordMatchingBoard, cards: List<HanziCard>, random: Random = Random.Default, pairCount: Int): WordMatchingBoard? {
    if (board.wordOrder.size == pairCount) return board
    if (board.wordOrder.size > pairCount || board.leftLayout.isNotEmpty()) return null
    val byId = cards.associateBy { it.id }
    val existing = board.wordOrder.mapNotNull(byId::get)
    if (existing.size != board.wordOrder.size) return null
    val extra = phraseMatchingCandidates(existing, cards, pairCount).map { it.id }.filter { it !in board.wordOrder }
        .take(pairCount - board.wordOrder.size)
    if (board.wordOrder.size + extra.size != pairCount) return null
    return board.copy(wordOrder = board.wordOrder + extra, translationOrder = board.translationOrder + extra.shuffled(random))
}

/** The decoys are distinct on the two sides and cannot form another legitimate pair. */
fun WordMatchingBoard.withDistractors(cards: List<HanziCard>, count: Int, random: Random = Random.Default): WordMatchingBoard {
    if (leftLayout.isNotEmpty() || count <= 0) return this
    val byId = cards.associateBy { it.id }
    val targets = wordOrder.mapNotNull(byId::get)
    if(targets.size != wordOrder.size) return this
    fun key(card: HanziCard) = matchingText(card.hanzi).replace(Regex("\\d+$"), "")
    val chosen = targets.toMutableList()
    val limit = minOf(count.coerceIn(0,MAX_MATCHING_DISTRACTOR_PAIRS), WORD_MATCHING_PAIR_COUNT-wordOrder.size)*2
    for(card in cards.distinctBy { it.id }) {
        if(chosen.size >= targets.size + limit) break
        if(card.hanzi.isBlank() || card.hanzi.trim().all(Char::isDigit) || card.translation.isBlank() || chosen.any { it.id==card.id || key(it)==key(card) ||
            matchingGlossesOverlap(it.translation,card.translation) }) continue
        chosen += card
    }
    val extras = chosen.drop(targets.size).map { it.id }.shuffled(random)
    val pairs = extras.size/2
    if(pairs == 0) return this
    return copy(leftLayout=(wordOrder + extras.take(pairs)).shuffled(random),
        rightLayout=(translationOrder + extras.drop(pairs).take(pairs)).shuffled(random))
}
