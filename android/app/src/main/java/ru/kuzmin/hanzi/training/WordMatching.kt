package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.ExerciseType
import java.text.Normalizer
import kotlin.random.Random

const val WORD_MATCHING_PAIR_COUNT = 8

data class MatchingBalanceEvent(val left: Long, val right: Long, val leftLost: Int = 0, val rightLost: Int = 0,
    val correct: Boolean = left == right) {
    val change get() = if (correct) 1 else -leftLost - rightLost
}

data class WordMatchingBoard(
    val wordOrder: List<Long>,
    val translationOrder: List<Long>,
    val matched: Set<Long> = emptySet(),
    val balanceEvents: List<MatchingBalanceEvent> = emptyList(),
    val balanceHistoryIncomplete: Boolean = false,
) {
    val balance get() = balanceEvents.sumOf { it.change }
    val complete get() = wordOrder.all { it in matched }
    fun accepts(left: Long, right: Long) = left in wordOrder && right in translationOrder && left !in matched && right !in matched
    fun answer(left: Long, right: Long): WordMatchingBoard {
        require(accepts(left, right))
        if (left != right) return this
        val completed = matched + left
        val aligned = completed.toList()
        return copy(wordOrder = aligned + wordOrder.filterNot { it in completed },
            translationOrder = aligned + translationOrder.filterNot { it in completed }, matched = completed)
    }
    fun answerWithBalance(left: Long, right: Long, counts: Map<Long, Int>): WordMatchingBoard {
        val event = if (left == right) MatchingBalanceEvent(left, right) else MatchingBalanceEvent(
            left, right, counts[left]?.coerceAtLeast(0) ?: 0, counts[right]?.coerceAtLeast(0) ?: 0)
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
            balanceEvents = events).takeIf { it.valid() && it.wordOrder.size == wordOrder.size }
    }
    fun valid() = wordOrder.size in 1..WORD_MATCHING_PAIR_COUNT && wordOrder.distinct().size == wordOrder.size &&
        wordOrder.toSet() == translationOrder.toSet() && translationOrder.distinct().size == wordOrder.size && matched.all { it in wordOrder } &&
        balanceEvents.all { it.left in wordOrder && it.right in wordOrder && it.leftLost >= 0 && it.rightLost >= 0 }
}

fun ExerciseType.isWordMatching() = this == ExerciseType.WORD_MATCH || this == ExerciseType.WORD_PINYIN_MATCH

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
fun standaloneMatchingAvailable(cards: List<HanziCard>, anchorId: Long, pinyinMode: Boolean): Boolean {
    val candidates = wordMatchingCandidates(matchingSelectionCards(cards, pinyinMode), anchorId,
        preserveInputOrder = true)
    return candidates.size == WORD_MATCHING_PAIR_COUNT && candidates.any { it.id == anchorId }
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
    val pool = cards.distinctBy { it.id }.filter { it.hanzi.isNotBlank() && it.translation.isNotBlank() }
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
fun fillWordMatchingBoard(board: WordMatchingBoard, cards: List<HanziCard>, random: Random = Random.Default): WordMatchingBoard? {
    if (board.wordOrder.size == WORD_MATCHING_PAIR_COUNT) return board
    val byId = cards.associateBy { it.id }
    val existing = board.wordOrder.mapNotNull(byId::get)
    if (existing.size != board.wordOrder.size) return null
    val extra = phraseMatchingCandidates(existing, cards).map { it.id }.filter { it !in board.wordOrder }
        .take(WORD_MATCHING_PAIR_COUNT - board.wordOrder.size)
    if (board.wordOrder.size + extra.size != WORD_MATCHING_PAIR_COUNT) return null
    return board.copy(wordOrder = board.wordOrder + extra, translationOrder = board.translationOrder + extra.shuffled(random))
}
