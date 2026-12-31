package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.DictionaryPhrase
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.cardHanziKey

fun phraseAssemblyCardKey(card: HanziCard): String = cardHanziKey(card.hanzi) + "\u0000" +
    card.pinyin.trim().lowercase().replace(Regex("\\s+"), "")

/** The same known-word segmentation for the exercise, mastery and queue cleanup. */
fun phraseAssemblyWords(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary): List<String>? =
    phraseWordsInVocabulary(phrase, vocabulary) ?: vocabulary.withLinkedWords(phrase.linkedHanzi)
        .takeIf { it !== vocabulary }?.let { phraseWordsInVocabulary(phrase, it) }

private fun phraseWordsInVocabulary(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary): List<String>? {
    val prepared = phrase.exerciseData[ExerciseType.SENTENCE_ORDER]?.orderingTokens
        ?.map { it.substringAfter('|') }
        ?.let { vocabulary.wordsWithBoundaries(phrase.content, it) }
        ?.takeIf { it.size >= 2 }
    return prepared ?: vocabulary.words(phrase.content)
}

/** Use the import's boundaries for the target card too, just as ordinary assembly does. */
fun phraseAssemblyWordsForCard(phrase: DictionaryPhrase,vocabulary: PhraseVocabulary,card: HanziCard): List<String>? {
    return phraseWordsForCardInVocabulary(phrase, vocabulary, card)
        ?: vocabulary.withLinkedWords(phrase.linkedHanzi).takeIf { it !== vocabulary }
            ?.let { phraseWordsForCardInVocabulary(phrase, it, card) }
}

private fun phraseWordsForCardInVocabulary(phrase: DictionaryPhrase,vocabulary: PhraseVocabulary,card: HanziCard): List<String>? {
    val target=cardHanziKey(card.hanzi)
    val prepared=phrase.cardExerciseData[phraseAssemblyCardKey(card)]?.get(ExerciseType.SENTENCE_ORDER)?.orderingTokens
        ?.map { it.substringAfter('|') }?.let { vocabulary.wordsWithBoundaries(phrase.content,it) }?.takeIf { target in it }
    if(prepared!=null) return prepared
    val words=phraseWordsInVocabulary(phrase,vocabulary) ?: return null
    return if(target in words) words else vocabulary.wordsContaining(phrase.content,target)
}

/** A phrase session requires both a readable phrase and a usable token for this card. */
fun phraseAssemblyAvailableForCard(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary, card: HanziCard): Boolean =
    phraseAssemblyWords(phrase, vocabulary).orEmpty().size >= 2 &&
        phraseAssemblyWordsForCard(phrase, vocabulary, card).orEmpty().size >= 2

/** Links are candidates, not a list of compulsory words: they can contain unused compounds. */
class PhraseWordResolver(private val vocabulary: PhraseVocabulary, knownCards: List<HanziCard>,
    linkedCards: List<HanziCard>, private val learnedIds: Set<Long>) {
    private val byId = (knownCards + linkedCards).associateBy { it.id }
    private val knownByWord = knownCards.groupBy(::phraseMatchingWordKey)

    fun wordIds(phrase: DictionaryPhrase, words: List<String>? = phraseAssemblyWords(phrase, vocabulary)): List<Long>? {
        if (words == null || words.size < 2) return null
        val linkedByWord = phrase.linkedCardIds.mapNotNull(byId::get).groupBy(::phraseMatchingWordKey)
        return words.distinct().map { word ->
            val candidates = linkedByWord[word].orEmpty().ifEmpty { knownByWord[word].orEmpty() }
            candidates.minWithOrNull(compareBy<HanziCard> { it.id !in learnedIds }.thenBy { it.id })?.id ?: return null
        }.distinct()
    }
}
