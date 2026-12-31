package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.cardHanziKey

/** Shared exercise capabilities. Mode-specific rotation and history stay outside the catalogue. */
internal enum class ExerciseForm { CHOICE, TONES, MATCHING, WRITING, ASSEMBLY, SEQUENTIAL, KEYBOARD, SPEAKING }

internal data class ExerciseDescriptor(
    val form: ExerciseForm = ExerciseForm.CHOICE,
    val contextual: Boolean = false,
    val audio: Boolean = false,
    val hanziPrompt: Boolean = false,
    val advanced: Boolean = false,
    val correction: ExerciseType = ExerciseType.HANZI_TO_TRANSLATION,
)

internal val ExerciseType.descriptor: ExerciseDescriptor get() = when (this) {
    ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN -> ExerciseDescriptor(hanziPrompt=true, correction=this)
    ExerciseType.HANZI_TO_TONES -> ExerciseDescriptor(hanziPrompt=true, correction=this)
    ExerciseType.HANZI_TO_TONE_GRID -> ExerciseDescriptor(ExerciseForm.TONES, hanziPrompt=true, advanced=true, correction=this)
    ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN,
    ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> ExerciseDescriptor(correction=this)
    ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION -> ExerciseDescriptor(audio=true)
    ExerciseType.WRITE_HANZI -> ExerciseDescriptor(ExerciseForm.WRITING, correction=ExerciseType.TRANSLATION_TO_HANZI)
    ExerciseType.WORD_MATCH -> ExerciseDescriptor(ExerciseForm.MATCHING)
    ExerciseType.WORD_PINYIN_MATCH -> ExerciseDescriptor(ExerciseForm.MATCHING, correction=ExerciseType.HANZI_TO_PINYIN)
    ExerciseType.WORD_ASSEMBLY -> ExerciseDescriptor(ExerciseForm.ASSEMBLY, correction=ExerciseType.TRANSLATION_TO_HANZI)
    ExerciseType.HANZI_COMPONENTS -> ExerciseDescriptor(ExerciseForm.ASSEMBLY, advanced=true, correction=ExerciseType.TRANSLATION_TO_HANZI)
    ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION -> ExerciseDescriptor(ExerciseForm.ASSEMBLY, contextual=true)
    ExerciseType.SENTENCE_STEPS, ExerciseType.SENTENCE_WRITING -> ExerciseDescriptor(ExerciseForm.SEQUENTIAL, contextual=true)
    ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_MATCH, ExerciseType.MINI_TEXT,
    ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS, ExerciseType.SENTENCE_ERROR -> ExerciseDescriptor(contextual=true)
    ExerciseType.KEYBOARD_HANZI -> ExerciseDescriptor(ExerciseForm.KEYBOARD, advanced=true, correction=ExerciseType.TRANSLATION_TO_HANZI)
    ExerciseType.KEYBOARD_PINYIN -> ExerciseDescriptor(ExerciseForm.KEYBOARD, hanziPrompt=true, advanced=true)
    ExerciseType.KEYBOARD_PHRASE -> ExerciseDescriptor(ExerciseForm.KEYBOARD, advanced=true)
    ExerciseType.SPEAK_HANZI -> ExerciseDescriptor(ExerciseForm.SPEAKING, hanziPrompt=true, advanced=true)
}

/** Structural eligibility is independent of the current review history and scheduling mode. */
internal fun structurallyAvailable(type: ExerciseType, card: HanziCard, audio: Boolean, writable: Set<String>): Boolean = when {
    type.descriptor.audio -> audio
    type == ExerciseType.WRITE_HANZI -> card.hanzi.any { it.toString() in writable }
    type == ExerciseType.WORD_ASSEMBLY -> canAssembleWord(cardHanziKey(card.hanzi))
    type == ExerciseType.HANZI_TO_TONES || type == ExerciseType.HANZI_TO_TONE_GRID -> canBuildToneExercise(card.pinyin)
    else -> true
}

/** Ordinary choices must not have several valid answers in the current vocabulary. */
internal fun isUnambiguousExercise(card: HanziCard, cards: List<HanziCard>, type: ExerciseType): Boolean {
    fun normalized(text: String) = text.trim().lowercase().replace(Regex("\\s+"), " ")
    return when (type) {
        ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> cards.count { normalized(it.pinyin) == normalized(card.pinyin) } == 1
        ExerciseType.TRANSLATION_TO_HANZI -> cards.filter { normalized(it.translation) == normalized(card.translation) }.map { it.hanzi }.distinct().size == 1
        ExerciseType.TRANSLATION_TO_PINYIN -> cards.filter { normalized(it.translation) == normalized(card.translation) }.map { normalized(it.pinyin) }.distinct().size == 1
        else -> structurallyAvailable(type, card, audio=true, writable=card.hanzi.map(Char::toString).toSet())
    }
}

/** Shared base for ordinary rotation and its mastery requirements. Advanced and matching tasks have separate gates. */
internal fun rotationBaseAvailable(type: ExerciseType, card: HanziCard, cards: List<HanziCard>,
    audio: Boolean, writable: Set<String>, contexts: Collection<ExerciseType>,
    allowToneGrid: Boolean = false, allowMatching: Boolean = false): Boolean {
    val info = type.descriptor
    if (info.advanced && !(type == ExerciseType.HANZI_TO_TONE_GRID && allowToneGrid)) return false
    if (info.form == ExerciseForm.MATCHING && !allowMatching) return false
    if (info.contextual && type !in contexts) return false
    return structurallyAvailable(type,card,audio,writable) && isUnambiguousExercise(card,cards,type)
}
