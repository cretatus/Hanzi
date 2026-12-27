package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.cardReadingKey
import ru.kuzmin.hanzi.data.cardHanziKey
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

/** Exhaust equal-length words globally before relaxing the word length. */
internal fun selectWordAnswerCards(
    correct: HanziCard, type: ExerciseType, answer: (HanziCard) -> String,
    rotation: List<HanziCard>, sameSet: List<HanziCard>, training: List<HanziCard>,
    fallback: () -> List<HanziCard>, excludedHanzi: Set<String> = emptySet(),
    random: Random = Random.Default,
    preserveCandidateOrder: Boolean = false,
): List<HanziCard> {
    val result = mutableListOf<HanziCard>()
    val answers=mutableMapOf(correct.id to answer(correct))
    fun label(card: HanziCard) = answers.getOrPut(card.id) { answer(card) }
    val labels = mutableSetOf(label(correct))
    val writtenAnswers = type in setOf(ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.PINYIN_TO_HANZI,
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_PINYIN)
    fun length(card: HanziCard) = card.hanzi.count { it in '\u3400'..'\u9fff' }
    val targetLength = length(correct)
    val translationInvolved = type in setOf(ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.PINYIN_TO_TRANSLATION,
        ExerciseType.AUDIO_TO_TRANSLATION, ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN)
    val glosses=mutableMapOf<String,MatchingGlossKey>()
    fun gloss(value: String)=glosses.getOrPut(value) { matchingGlossKey(value) }
    val targetGloss=if(translationInvolved) gloss(correct.translation) else null
    val listening=type==ExerciseType.AUDIO_TO_HANZI || type==ExerciseType.AUDIO_TO_TRANSLATION
    val targetReading=if(listening) cardReadingKey(correct.pinyin) else ""
    val sameLength: (HanziCard) -> Boolean = { !writtenAnswers || length(it) == targetLength }
    val shorter: (HanziCard) -> Boolean = { writtenAnswers && length(it) < targetLength }
    fun take(source: List<HanziCard>, count: Int = 4 - result.size, shape: (HanziCard) -> Boolean) {
        if (count <= 0) return
        val candidates=if(preserveCandidateOrder) source else source.shuffled(random)
        val goal=result.size+count
        for(candidate in candidates) {
            if(candidate.id==correct.id || !shape(candidate) || candidate.hanzi.trim().let { it.isNotEmpty() && it.all(Char::isDigit) }) continue
            if(excludedHanzi.isNotEmpty() && cardHanziKey(candidate.hanzi) in excludedHanzi) continue
            if(listening && cardReadingKey(candidate.pinyin)==targetReading) continue
            val text=label(candidate)
            if(text.isBlank() || text in labels) continue
            if(targetGloss!=null && matchingGlossesOverlap(targetGloss,gloss(candidate.translation))) continue
            result+=candidate; labels+=text
            if(result.size==goal) break
        }
    }
    val global by lazy(fallback)
    take(rotation, 2, sameLength)
    take(sameSet, 2, sameLength)
    take(training, shape = sameLength)
    if (result.size < 4) take(global, shape = sameLength)
    if (writtenAnswers && result.size < 4) {
        take(rotation, shape = shorter)
        take(sameSet, shape = shorter)
        take(training, shape = shorter)
        take(global, shape = shorter)
    }
    if (result.size < 4) {
        take(rotation, shape = { true })
        take(sameSet, shape = { true })
        take(training, shape = { true })
        take(global, shape = { true })
    }
    return result
}

/** Listening choices must distinguish words, rather than only their tones. */
internal fun isDistinctListeningAnswer(type: ExerciseType, correctPinyin: String, candidatePinyin: String): Boolean =
    type !in setOf(ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION) ||
        cardReadingKey(correctPinyin) != cardReadingKey(candidatePinyin)

/** Fill a short local choice pool without enrolling the fallback cards in training. */
internal fun completeWordAnswerOptions(
    correct: String,
    preferredDistractors: List<String>,
    random: Random = Random.Default,
    fallbackOptions: () -> Sequence<String>,
): List<String> {
    val distractors = linkedSetOf<String>()
    fun add(options: Sequence<String>) {
        for (option in options) {
            if (distractors.size == 4) break
            if (option.isNotBlank() && option != correct) distractors += option
        }
    }
    add(preferredDistractors.asSequence())
    if (distractors.size < 4) add(fallbackOptions())
    return (distractors + correct).shuffled(random)
}
