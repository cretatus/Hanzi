package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.DictionaryPhrase
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.phraseContentKey

enum class PhraseWordState { LEARNED, INTRODUCED, BLOCKING }
data class PhraseWordStatus(val word: String, val state: PhraseWordState)
data class PhraseUnlockStatus(val words: List<PhraseWordStatus>, val unavailableWords: List<String> = emptyList())
data class PhraseNewCard(val id: Long, val word: String, val enqueuedAt: Long = 0)

/** Read-only, session-local plan. Word identity matches PhraseVocabulary, not import row IDs. */
class PhraseUnlockPlanner(
    knownWords: Collection<String>,
    learnedWords: Collection<String>,
    candidates: List<PhraseNewCard>,
) {
    private fun normalized(word: String) = word.trim().replace(Regex("\\d+$"), "")
    private val known = knownWords.map(::normalized).filter(String::isNotBlank).toSet()
    private val learned = learnedWords.map(::normalized).toSet()
    private val cards = candidates.sortedWith(compareBy<PhraseNewCard> { it.enqueuedAt != 0L }
        .thenBy { it.enqueuedAt }.thenBy { it.id }).groupBy { normalized(it.word) }.mapValues { it.value.first() }
    private val vocabulary = PhraseVocabulary(known)
    private val possible = PhraseVocabulary(known + cards.keys)

    private fun tokens(phrase: DictionaryPhrase, current: PhraseVocabulary): List<String>? {
        // Exactly the same whole-phrase gate as training. Prepared boundaries cannot bypass it.
        if (current.words(phrase.content) == null) return null
        val prepared = phrase.exerciseData[ExerciseType.SENTENCE_ORDER]?.orderingTokens?.map { it.substringAfter('|') }
        return prepared?.let { current.wordsWithBoundaries(phrase.content, it) } ?: current.words(phrase.content)
    }

    private fun plannedPath(phrase: DictionaryPhrase, introduced: Set<String>): List<String>? {
        val current = PhraseVocabulary(introduced)
        val prepared = phrase.exerciseData[ExerciseType.SENTENCE_ORDER]?.orderingTokens?.map { it.substringAfter('|') }
            ?.let { possible.wordsWithBoundaries(phrase.content, it) }
        // Prefer explicit import boundaries, but verify that the selected cards really open training.
        return listOfNotNull(prepared, possible.words(phrase.content)).firstOrNull { path ->
            val missing = path.filter { current.words(it) == null }.distinct()
            path.size >= 2 && missing.all { it in cards } &&
                tokens(phrase, PhraseVocabulary(introduced + missing)).orEmpty().size >= 2
        }
    }

    fun inspect(phrase: DictionaryPhrase): PhraseUnlockStatus {
        val readable = tokens(phrase, vocabulary)
        val planned = readable ?: plannedPath(phrase, known)
        val words = planned ?: phrase.exerciseData[ExerciseType.SENTENCE_ORDER]?.orderingTokens
            ?.map { it.substringAfter('|') }?.takeIf { it.joinToString("") == phrase.content.filter { c -> c in '\u3400'..'\u9fff' } }
            ?: phrase.content.filter { it in '\u3400'..'\u9fff' }.map(Char::toString)
        val result = words.flatMap { word -> vocabulary.words(word) ?: listOf(word) }.map { word ->
            val state = when {
                word in learned -> PhraseWordState.LEARNED
                vocabulary.words(word) != null -> PhraseWordState.INTRODUCED
                else -> PhraseWordState.BLOCKING
            }
            PhraseWordStatus(word, state)
        }
        return PhraseUnlockStatus(result, result.filter { it.state == PhraseWordState.BLOCKING && it.word !in cards }
            .map { it.word }.distinct())
    }

    /** Stable text order; skip impossible phrases and simulate introduction, never completion. */
    fun priorities(phrases: List<DictionaryPhrase>): Map<Long, Int> {
        val introduced = known.toMutableSet()
        val priorities = linkedMapOf<Long, Int>()
        val seen = mutableSetOf<String>()
        for (phrase in phrases) {
            if (!seen.add(phraseContentKey(phrase.content))) continue
            val current = PhraseVocabulary(introduced)
            if (tokens(phrase, current) != null) continue
            val path = plannedPath(phrase, introduced) ?: continue
            val missing = path.filter { current.words(it) == null }.distinct()
            if (missing.any { it !in cards }) continue
            val future = PhraseVocabulary(introduced + missing)
            if (tokens(phrase, future) == null) continue
            missing.forEach { word ->
                val id = cards.getValue(word).id
                priorities.putIfAbsent(id, priorities.size)
                introduced += word
            }
        }
        return priorities
    }
}
