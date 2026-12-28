package ru.kuzmin.hanzi.training

import java.text.Normalizer
import ru.kuzmin.hanzi.data.ExerciseType

internal val keyboardTypes = ExerciseType.entries.filter { it.descriptor.form == ExerciseForm.KEYBOARD }.toSet()
internal val basicTranslationTypes = setOf(ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN,
    ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION, ExerciseType.TRANSLATION_TO_HANZI,
    ExerciseType.TRANSLATION_TO_PINYIN)

internal fun keyboardAnswerKey(value: String, pinyin: Boolean): String {
    val normalized = Normalizer.normalize(value.trim(),Normalizer.Form.NFC)
    return if(pinyin) normalized.lowercase().replace('v','ü').replace("u:","ü").replace(Regex("[\\s'’]+"),"")
    else normalized.replace(Regex("\\s+"),"")
}

internal fun nextKeyboardGapCount(used: Int, total: Int, correct: Boolean): Int =
    (used + if(correct) 1 else -1).coerceIn(1,total.coerceAtLeast(1))

/** Alternate the available keyboard phrase with the existing assembly/chain sequence. */
internal fun selectDedicatedPhraseExercise(preferred: ExerciseType, keyboardAvailable: Boolean,
    lastWasKeyboard: Boolean, retry: ExerciseType? = null, previous: ExerciseType? = null): ExerciseType = when {
    retry == ExerciseType.KEYBOARD_PHRASE && keyboardAvailable -> retry
    retry != null -> ExerciseType.SENTENCE_ORDER
    keyboardAvailable && !lastWasKeyboard && previous != ExerciseType.KEYBOARD_PHRASE -> ExerciseType.KEYBOARD_PHRASE
    else -> preferred
}
