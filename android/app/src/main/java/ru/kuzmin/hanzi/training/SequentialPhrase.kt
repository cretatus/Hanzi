package ru.kuzmin.hanzi.training

import kotlin.random.Random
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.SequentialPhraseStep
import ru.kuzmin.hanzi.data.cardHanziKey
import ru.kuzmin.hanzi.data.cardReadingKey

/** Record each choice, including repeated words and the actual loss of both cards on an error. */
fun sequentialPhraseBalanceEvent(target: Long, choice: Long, counts: Map<Long, Int>): MatchingBalanceEvent =
    sequentialPhraseBalanceEvent(target,choice,counts,emptySet())

fun sequentialPhraseBalanceEvent(target: Long, choice: Long, counts: Map<Long, Int>, learned: Set<Long>,
    reviewStartingCorrectAnswers: Int = 3, previouslyLearned: Set<Long> = emptySet()): MatchingBalanceEvent =
    if (target == choice) MatchingBalanceEvent(target, choice, correctCredit = if (target in learned || target in previouslyLearned) 0 else 1)
    else MatchingBalanceEvent(target, choice, matchingErrorLoss(counts[target] ?: 0,target in learned,reviewStartingCorrectAnswers),
        matchingErrorLoss(counts[choice] ?: 0,choice in learned,reviewStartingCorrectAnswers))

/** A word knocked out of the learned state in this chain gets no cycle credit until the chain ends. */
internal fun CardScheduler.answerSequentialChoice(card: ScheduledCard, correct: Boolean, now: Long,
    previouslyLearned: Boolean): ScheduledCard = when {
    !correct -> answerMatchingError(card, now)
    previouslyLearned && card.status == CardStatus.LEARNING -> card.copy(
        totalPresentations = card.totalPresentations + 1, totalCorrect = card.totalCorrect + 1,
        globalCorrectStreak = card.globalCorrectStreak + 1)
    else -> answerPhraseMatching(card, true, now)
}

private data class SequentialCandidate(val card: HanziCard, val hanzi: String, val reading: String,
    val characters: Set<Char>, val gloss: MatchingGlossKey)

/** Prepare normalized forms once for all comparisons and repeated words in a phrase. */
private class SequentialPhraseCandidates(linked: List<HanziCard>, known: List<HanziCard>,
    introducedDistractorsOnly: Boolean, private val audio: Boolean = false) {
    private val pool = (linked + known).distinctBy { it.id }.filterNot { it.hanzi.trim().let { word -> word.isNotEmpty() && word.all(Char::isDigit) } }.map { card ->
        val hanzi = cardHanziKey(card.hanzi)
        SequentialCandidate(card, hanzi, cardReadingKey(card.pinyin), hanzi.toSet(), matchingGlossKey(card.translation))
    }
    private val byHanzi = pool.groupBy { it.hanzi }
    private val distractors = if (introducedDistractorsOnly) {
        val knownIds = known.mapTo(hashSetOf()) { it.id }
        pool.filter { it.card.id in knownIds }
    } else pool

    private fun targets(words: List<String>): List<SequentialCandidate>? {
        if (words.size < 2) return null
        return words.map { byHanzi[it]?.firstOrNull() ?: return null }
            .takeIf { it.all { candidate -> candidate.card.translation.isNotBlank() } }
    }

    private fun eligible(target: SequentialCandidate, candidate: SequentialCandidate) =
        candidate.card.id != target.card.id && candidate.hanzi != target.hanzi &&
            (!audio || candidate.reading != target.reading) &&
            !matchingGlossesOverlap(target.gloss, candidate.gloss)

    fun steps(words: List<String>, random: Random): List<SequentialPhraseStep>? {
        val targets = targets(words) ?: return null
        return targets.map { target ->
            fun score(candidate: SequentialCandidate): Int {
                val shared = target.characters.count { it in candidate.characters }
                val positions = target.hanzi.zip(candidate.hanzi).count { it.first == it.second }
                val sameSound = if (candidate.reading == target.reading) 100 else 0
                return (if (candidate.hanzi.length == target.hanzi.length) 10000
                    else -100 * kotlin.math.abs(candidate.hanzi.length - target.hanzi.length)) +
                    shared * 100 + positions * 10 + sameSound
            }
            val ranked = distractors.filter { eligible(target, it) }.shuffled(random)
                .map { it to score(it) }.sortedByDescending { it.second }
            val selected = mutableListOf<SequentialCandidate>()
            ranked.forEach { (candidate, _) ->
                if (selected.size < 4 && selected.none { it.hanzi == candidate.hanzi ||
                        (audio && it.reading == candidate.reading) || matchingGlossesOverlap(it.gloss, candidate.gloss) }) selected += candidate
            }
            // Preserve the fallback and random sequence of the existing selector.
            for (candidate in distractors.shuffled(random)) {
                if (selected.size >= 4) break
                if (eligible(target, candidate) && candidate.card.translation.isNotBlank() &&
                    selected.none { it.hanzi == candidate.hanzi || (audio && it.reading == candidate.reading) ||
                        matchingGlossesOverlap(it.gloss, candidate.gloss) }) {
                    selected += candidate
                }
            }
            if (selected.isEmpty() || (audio && selected.size < 2)) return null
            SequentialPhraseStep(target.card, (listOf(target.card) + selected.map { it.card }).shuffled(random))
        }
    }
}

fun sequentialPhraseAvailable(words: List<String>, linked: List<HanziCard>, known: List<HanziCard>,
    introducedDistractorsOnly: Boolean = false): Boolean {
    if (words.size < 2) return false
    val pool = (linked + known).distinctBy { it.id }.filterNot { it.hanzi.trim().let { word -> word.isNotEmpty() && word.all(Char::isDigit) } }
    val required = words.toSet()
    val targets = mutableMapOf<String, HanziCard>()
    for (card in pool) {
        val key = cardHanziKey(card.hanzi)
        if (key in required) targets.putIfAbsent(key, card)
        if (targets.size == required.size) break
    }
    if (targets.size != required.size || targets.values.any { it.translation.isBlank() }) return false
    val distractors = if (introducedDistractorsOnly) {
        val knownIds = known.mapTo(hashSetOf()) { it.id }
        pool.filter { it.id in knownIds }
    } else pool
    return targets.values.all { target ->
        val targetWord = cardHanziKey(target.hanzi)
        val targetGloss = matchingGlossKey(target.translation)
        distractors.any { it.id != target.id && cardHanziKey(it.hanzi) != targetWord &&
            !matchingGlossesOverlap(targetGloss, matchingGlossKey(it.translation)) }
    }
}

/** Use linked word identities first, then other known cards for missing phrase words and choices. */
fun sequentialPhraseSteps(words: List<String>, linked: List<HanziCard>, known: List<HanziCard>,
    random: Random = Random.Default, introducedDistractorsOnly: Boolean = false,
    audio: Boolean = false): List<SequentialPhraseStep>? =
    SequentialPhraseCandidates(linked, known, introducedDistractorsOnly, audio).steps(words, random)

/** Drawing requires a complete stroke model for every character, not alternate answers. */
internal fun drawnPhraseSteps(words: List<String>, linked: List<HanziCard>, known: List<HanziCard>,
    writable: Set<String>): List<SequentialPhraseStep>? {
    if (words.size < 2) return null
    val byWord = (linked + known).groupBy { cardHanziKey(it.hanzi) }
    return words.map { word ->
        val target = byWord[word]?.firstOrNull() ?: return null
        if (target.translation.isBlank() || target.pinyin.isBlank() || word.isEmpty() ||
            word.any { it.toString() !in writable }) return null
        SequentialPhraseStep(target, listOf(target))
    }
}

internal const val DRAWING_CHAIN_HINT_AFTER_ERRORS = 3

/** Only hints cost word credit; individual stroke retries are not word answers. */
internal fun CardScheduler.answerDrawnPhraseWord(card: ScheduledCard, hints: Int, now: Long,
    previouslyLearned: Boolean): ScheduledCard {
    require(hints >= 0)
    if (hints == 0) return answerSequentialChoice(card, true, now, previouslyLearned)
    val failed = answerMatchingError(card, now)
    return failed.copy(cycleCorrect = (failed.cycleCorrect - (hints - 1)).coerceAtLeast(0))
}
