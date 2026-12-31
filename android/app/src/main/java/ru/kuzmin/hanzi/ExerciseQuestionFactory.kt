package ru.kuzmin.hanzi

import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import kotlin.random.Random

internal fun makeQuestion(
    card: HanziCard,
    rotationCards: List<HanziCard>,
    sameSetCards: List<HanziCard>,
    allTrainingCards: List<HanziCard>,
    type: ExerciseType,
    writingAudioEnabled: Boolean = false,
    writableHanzi: Set<String> = emptySet(),
    phrasePool: List<DictionaryPhrase> = emptyList(),
    knownPhraseCards: PhraseVocabulary = PhraseVocabulary(),
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
    fallbackAnswerCards: () -> List<HanziCard> = { emptyList() },
    excludedDistractorHanzi: Set<String> = emptySet(),
    writingCharacterFor: (List<String>) -> String = { it.first() },
    preserveCandidateOrder: Boolean = false,
    componentParts: Map<String, HanziParts> = emptyMap(),
    writingRequiredTailFor: (String) -> Int = { 1 },
): TrainingQuestion {
    if(type == ExerciseType.KEYBOARD_HANZI) return TrainingQuestion(card,type,
        ru.kuzmin.hanzi.training.translationSense(card.translation),ru.kuzmin.hanzi.data.cardHanziKey(card.hanzi),emptyList())
    if(type == ExerciseType.KEYBOARD_PINYIN) return TrainingQuestion(card,type,card.hanzi,card.pinyin,emptyList())
    if (type.isContextExercise()) {
        if (contextExerciseAvailable(card, type, phrasePool, knownPhraseCards)) {
            return makeContextQuestion(card, type, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks)
        }
        // The selected type can become stale when a linked phrase is deleted,
        // filtered from "New phrases", or stops being readable. A normal
        // question is a safe fallback; the effect above stores its type.
        return makeQuestion(
            card, rotationCards, sameSetCards, allTrainingCards,
            ExerciseType.HANZI_TO_TRANSLATION, writingAudioEnabled,
            writableHanzi, phrasePool, knownPhraseCards,
            phrasePresentationCounts, phraseOrderStreaks, fallbackAnswerCards, excludedDistractorHanzi, writingCharacterFor,
            preserveCandidateOrder, componentParts, writingRequiredTailFor,
        )
    }
    if (type == ExerciseType.HANZI_TO_TONES || type == ExerciseType.HANZI_TO_TONE_GRID) {
        return TrainingQuestion(card, type, card.hanzi, card.pinyin, toneOptions(card.pinyin))
    }
    if (type == ExerciseType.HANZI_COMPONENTS) {
        componentAssemblyQuestion(card, componentParts, rotationCards)?.let { return it }
        return makeQuestion(card, rotationCards, sameSetCards, allTrainingCards, ExerciseType.HANZI_TO_TRANSLATION)
    }
    if (type == ExerciseType.WORD_ASSEMBLY) {
        val word = ru.kuzmin.hanzi.data.cardHanziKey(card.hanzi)
        if (!ru.kuzmin.hanzi.training.canAssembleWord(word)) return makeQuestion(card, rotationCards,
            sameSetCards, allTrainingCards, ExerciseType.HANZI_TO_TRANSLATION, fallbackAnswerCards = fallbackAnswerCards)
        val task = ru.kuzmin.hanzi.training.makeWordAssemblyTask(word,
            (rotationCards + sameSetCards + allTrainingCards).map { it.hanzi },
            similarity = { first, second -> componentSimilarity(componentParts[first], componentParts[second]) })
        return TrainingQuestion(card, type, ru.kuzmin.hanzi.training.translationSense(card.translation), word, emptyList(),
            orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
    }
    if (type == ExerciseType.WRITE_HANZI) {
        val characters: List<String> = card.hanzi.map(Char::toString).filter(writableHanzi::contains)
        val writingHanzi = writingCharacterFor(characters)
        val writingIndex = card.hanzi.indexOf(writingHanzi)
        val source = buildList {
            add(WritingPromptSource.PINYIN)
            add(WritingPromptSource.TRANSLATION)
            if (writingAudioEnabled) add(WritingPromptSource.AUDIO)
        }.random()
        val question = when (source) {
            WritingPromptSource.PINYIN -> card.pinyin
            WritingPromptSource.TRANSLATION -> ru.kuzmin.hanzi.training.translationSense(card.translation)
            WritingPromptSource.AUDIO -> ""
        }
        return TrainingQuestion(
            card, type, question, card.hanzi, emptyList(), source,
            writingHanzi = writingHanzi,
            writingCharacterIndex = writingIndex,
            writingCharacterTotal = hanziCharacterCount(card.hanzi),
            writingRequiredTailStrokes = writingRequiredTailFor(writingHanzi),
        )
    }
    val senseById = mutableMapOf<Long, String>()
    fun sense(current: HanziCard) = senseById.getOrPut(current.id) { ru.kuzmin.hanzi.training.translationSense(current.translation) }
    val answer: (HanziCard) -> String = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.HANZI_TO_PINYIN -> { current -> current.pinyin }
        ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TONE_GRID -> { current -> current.pinyin }
        ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.KEYBOARD_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.TRANSLATION_TO_PINYIN, ExerciseType.KEYBOARD_PINYIN -> { current -> current.pinyin }
        ExerciseType.AUDIO_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.AUDIO_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.WRITE_HANZI, ExerciseType.SPEAK_HANZI -> { current -> current.hanzi }
        ExerciseType.WORD_MATCH -> { current -> current.translation }
        ExerciseType.WORD_PINYIN_MATCH -> { current -> current.pinyin }
        ExerciseType.WORD_ASSEMBLY, ExerciseType.HANZI_COMPONENTS -> { current -> current.hanzi }
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR, ExerciseType.SENTENCE_STEPS, ExerciseType.SENTENCE_WRITING, ExerciseType.KEYBOARD_PHRASE -> { current -> current.translation }
    }
    val correct = answer(card)
    val distractors = ru.kuzmin.hanzi.training.selectWordAnswerCards(card, type, answer,
        rotationCards, sameSetCards, allTrainingCards, fallbackAnswerCards, excludedDistractorHanzi,
        preserveCandidateOrder = preserveCandidateOrder)
    val optionCards = (listOf(card) + distractors).associateBy(answer)
    val options = completeWordAnswerOptions(correct, distractors.map(answer)) { emptySequence() }
    val question = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TONE_GRID,
        ExerciseType.KEYBOARD_PINYIN, ExerciseType.SPEAK_HANZI -> card.hanzi
        ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN, ExerciseType.KEYBOARD_HANZI -> sense(card)
        ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> card.pinyin
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION -> ""
        ExerciseType.WRITE_HANZI -> ""
        ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH -> ""
        ExerciseType.WORD_ASSEMBLY, ExerciseType.HANZI_COMPONENTS -> card.translation
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR, ExerciseType.SENTENCE_STEPS, ExerciseType.SENTENCE_WRITING, ExerciseType.KEYBOARD_PHRASE -> ""
    }
    return TrainingQuestion(card, type, question, correct, options, optionCards = options.associateWith { optionCards.getValue(it) })
}

internal fun ExerciseType.isContextExercise() = descriptor.contextual
internal fun ExerciseType.isAssemblyExercise() = descriptor.form == ExerciseForm.ASSEMBLY

internal val contextExerciseTypes = listOf(
    ExerciseType.SENTENCE_GAP,
    ExerciseType.SENTENCE_ORDER,
    ExerciseType.SENTENCE_TRANSLATION,
    ExerciseType.SENTENCE_STEPS,
    ExerciseType.SENTENCE_WRITING,
    ExerciseType.SENTENCE_MATCH,
    ExerciseType.MINI_TEXT,
    ExerciseType.COLLOCATION,
    ExerciseType.CONFUSABLE_WORDS,
    ExerciseType.SENTENCE_ERROR,
)

internal fun linkedPhrases(
    card: HanziCard,
    phrasePool: List<DictionaryPhrase>,
    exerciseType: ExerciseType? = null,
): List<DictionaryPhrase> = phrasePool.filter { phrase ->
    card.id in phrase.linkedCardIds && phrase.content.contains(card.hanzi.trim().replace(Regex("\\d+$"), "")) &&
        (exerciseType == null || exerciseType.isAssemblyExercise() || exerciseType?.isSequential == true || (exerciseType in phrase.exerciseTypes &&
            (exerciseType in phrase.cardExerciseData[phraseExerciseCardKey(card)].orEmpty() || exerciseType in phrase.exerciseData)))
}

/** Matches the normalized JSON key used by the bundled phrase loader. */
private fun phraseExerciseCardKey(card: HanziCard): String =
    ru.kuzmin.hanzi.training.phraseAssemblyCardKey(card)

internal fun contextExerciseAvailable(
    card: HanziCard,
    type: ExerciseType,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
): Boolean {
    val linked = linkedPhrases(card, phrasePool, type)
    if (linked.none { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_TRANSLATION || translationExerciseAvailable(phrase.translation)) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseOrderWords(phrase, knownPhraseCards, card).orEmpty().size >= 2) &&
                (!type.isSequential || phraseWords(phrase, knownPhraseCards).orEmpty().size >= 2)
        }) return false
    return when (type) {
        ExerciseType.CONFUSABLE_WORDS -> linked.any {
            type in it.exerciseData || type in it.cardExerciseData[phraseExerciseCardKey(card)].orEmpty()
        } || card.hanzi in confusableOptions
        else -> type.isContextExercise()
    }
}

internal fun availableContextExerciseTypes(
    card: HanziCard?,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
): List<ExerciseType> = card?.let { current ->
    contextExerciseTypes.filter { contextExerciseAvailable(current, it, phrasePool, knownPhraseCards) }
} ?: emptyList()

/** Splits the Chinese part of a phrase exclusively into words already known to the learner. */
internal fun phraseWords(
    phrase: DictionaryPhrase,
    knownPhraseCards: PhraseVocabulary,
): List<String>? {
    return phraseAssemblyWords(phrase, knownPhraseCards)
}

/** Prefer imported word boundaries; force the current card into a whole token if necessary. */
internal fun phraseOrderWords(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary, card: HanziCard): List<String>? {
    return ru.kuzmin.hanzi.training.phraseAssemblyWordsForCard(phrase,vocabulary,card)
}

internal fun phraseCanBeRead(phrase: DictionaryPhrase, knownPhraseCards: PhraseVocabulary): Boolean =
    phraseWords(phrase, knownPhraseCards) != null

private val confusableOptions = mapOf(
    "想" to listOf("会", "能", "可以", "要"),
    "会" to listOf("想", "能", "可以", "要"),
    "能" to listOf("想", "会", "可以", "要"),
    "可以" to listOf("想", "会", "能", "要"),
    "再" to listOf("又", "也", "都", "还"),
    "又" to listOf("再", "也", "都", "还"),
)

/** Builds the first, intentionally compact, version of the seven HSK context exercises. */
internal fun makeContextQuestion(
    card: HanziCard,
    type: ExerciseType,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
    sentenceWordsOverride: List<String>? = null,
): TrainingQuestion {
    val related = linkedPhrases(card, phrasePool, type)
        .filter { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseOrderWords(phrase, knownPhraseCards, card).orEmpty().size >= 2)
        }
    check(related.isNotEmpty()) { "Context exercise requires a phrase linked to the current card" }
    val phrase = related.minWith(compareBy<DictionaryPhrase> { phrasePresentationCounts[it.id] ?: 0 }
        .thenBy { it.textKey }.thenBy { it.number })
    if (type == ExerciseType.SENTENCE_ORDER) {
        val words = sentenceWordsOverride ?: checkNotNull(phraseOrderWords(phrase, knownPhraseCards, card))
        val target = card.hanzi.trim().replace(Regex("\\d+$"), "").takeIf { it in words } ?: words.first()
        val task = makeSentenceOrderTask(
            words, target, phraseOrderStreaks[phrase.id] ?: 0,
            knownPhraseCards.distractorWords.map { it.trim().replace(Regex("\\d+$"), "") }, phrase.content,
        )
        return TrainingQuestion(card, type, phrase.translation, words.joinToString(""), emptyList(),
            phrase = phrase, orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
    }
    (phrase.cardExerciseData[phraseExerciseCardKey(card)]?.get(type) ?: phrase.exerciseData[type])?.let { prepared ->
        val preparedOptions = (prepared.options + prepared.correct).filter(String::isNotBlank).distinct().shuffled()
        return TrainingQuestion(
            card = card,
            type = type,
            question = prepared.question,
            correctAnswer = prepared.correct,
            options = preparedOptions,
            phrase = phrase,
            orderingTokens = prepared.orderingTokens,
        )
    }
    val allWords = phrasePool.flatMap { it.linkedHanzi }.filter(String::isNotBlank).distinct()
    fun options(correct: String, candidates: List<String>, fallback: List<String> = emptyList()): List<String> {
        val distractors = (candidates + fallback)
            .asSequence().filter { it.isNotBlank() && it != correct }.distinct().shuffled().take(4).toList()
        return (distractors + correct).distinct().shuffled()
    }
    fun gap(sentence: String, word: String): String = sentence.replaceFirst(word, "____")
    fun splitSentence(value: String): Pair<String, String> {
        val characters = value.filter { it in '\u3400'..'\u9fff' }
        val splitAt = (characters.length / 2).coerceAtLeast(1)
        return characters.take(splitAt) to characters.drop(splitAt)
    }

    return when (type) {
        ExerciseType.SENTENCE_GAP -> {
            val word = card.hanzi
            TrainingQuestion(card, type, gap(phrase.content, word), word, options(word, allWords), phrase = phrase)
        }
        ExerciseType.SENTENCE_ORDER -> error("Sentence assembly is constructed above")
        ExerciseType.SENTENCE_MATCH -> {
            val (start, end) = splitSentence(phrase.content)
            val endings = phrasePool.filter { it.id != phrase.id }.map { splitSentence(it.content).second }
            TrainingQuestion(card, type, "$start …", end, options(end, endings), phrase = phrase)
        }
        ExerciseType.MINI_TEXT -> {
            val text = phrasePool.filter { it.textKey == phrase.textKey }.sortedBy { it.number }
            val fact = text[(card.id % text.size).toInt()]
            val distractors = phrasePool.filter { it.textKey != phrase.textKey }.map { it.translation }
            TrainingQuestion(card, type, text.joinToString("\n") { it.content }, fact.translation, options(fact.translation, distractors), phrase = fact)
        }
        ExerciseType.COLLOCATION -> {
            val word = card.hanzi
            TrainingQuestion(card, type, gap(phrase.content, word), word, options(word, allWords, listOf("个", "口", "家", "块", "点", "本", "只", "杯")), phrase = phrase)
        }
        ExerciseType.CONFUSABLE_WORDS -> {
            TrainingQuestion(
                card, type, gap(phrase.content, card.hanzi), card.hanzi,
                options(card.hanzi, confusableOptions.getValue(card.hanzi)), phrase = phrase,
            )
        }
        ExerciseType.SENTENCE_ERROR -> {
            val correct = phrase.content
            val noTarget = correct.replaceFirst(card.hanzi, "")
            val repeatedTarget = correct.replaceFirst(card.hanzi, card.hanzi + card.hanzi)
            val withoutEnd = correct.dropLastWhile { it !in '\u3400'..'\u9fff' }.dropLast(1) + "。"
            TrainingQuestion(
                card, type, "", correct,
                listOf(correct, noTarget, repeatedTarget, withoutEnd).distinct().shuffled(),
                phrase = phrase,
            )
        }
        else -> error("Not a context exercise: $type")
    }
}

/** Source-only suffixes distinguish homonyms in storage and are never part of the word. */
internal fun displayHanzi(value: String): String = value.replace(Regex("(?<=\\p{IsHan})\\d+$"), "")

internal fun hanziCharacterCount(hanzi: String): Int =
    hanzi.count { it in '\u3400'..'\u9FFF' }

internal fun ExerciseType.hanziIsQuestion() = descriptor.hanziPrompt

internal fun ExerciseType.isAudioExercise() = descriptor.audio

internal fun exerciseTypeFor(
    card: HanziCard?,
    cards: List<HanziCard>,
    previous: ExerciseType?,
    audioExercisesEnabled: Boolean = false,
    writableHanzi: Set<String> = emptySet(),
    contextExercises: List<ExerciseType> = emptyList(),
    firstReviewHistory: List<ExerciseAnswerStats>? = null,
): ExerciseType {
    if (card == null) return ExerciseType.HANZI_TO_TRANSLATION
    val available = ExerciseType.entries.filter { type ->
        rotationBaseAvailable(type,card,cards,audioExercisesEnabled,writableHanzi,contextExercises)
    }
    firstReviewHistory?.let { history -> worstReviewExercise(history, available)?.let { return it } }
    val alternatives = available.filter { it != previous }
    val candidates = alternatives.ifEmpty { available }.ifEmpty { listOf(ExerciseType.HANZI_TO_TRANSLATION) }
    val contextualCandidates = candidates.filter(ExerciseType::isContextExercise)
    if (contextualCandidates.isNotEmpty() && Random.nextInt(4) == 0) return contextualCandidates.random()
    // Drawing takes longer than a multiple-choice question. Give eligible
    // single HSK-1 characters a visible, but not dominant, 25% chance.
    if (ExerciseType.WRITE_HANZI in candidates && Random.nextInt(4) == 0) return ExerciseType.WRITE_HANZI
    return candidates.filter { it != ExerciseType.WRITE_HANZI }.ifEmpty { candidates }.random()
}
