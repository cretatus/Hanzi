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

/** Reveal a stable prefix and practice the same suffix as the number of gaps grows. */
data class KeyboardWordTask(val units: List<String>, val level: Int, val pinyin: Boolean) {
    val advanced: Boolean get() = level > units.size
    val missing: List<String> get() = units.takeLast(level.coerceIn(1,units.size.coerceAtLeast(1)))
    val visible: List<String> get() = units.dropLast(missing.size)
    val expected: List<String> get() = if (pinyin) missing else listOf(missing.joinToString(""))
}

internal fun nextKeyboardWordLevel(level: Int, total: Int, correct: Boolean): Int =
    (level + if (correct) 1 else -1).coerceIn(1,total.coerceAtLeast(1)+1)

internal const val WRONG_KEYBOARD_PREFIX = "✗ "

/** Negative credit is a tone-only penalty; 1 means an ordinary spelling failure. */
internal fun keyboardWordCredit(task: KeyboardWordTask?, answer: String): Int {
    if (task?.pinyin != true || !answer.startsWith(WRONG_KEYBOARD_PREFIX)) return 1
    val entered = answer.removePrefix(WRONG_KEYBOARD_PREFIX).split(" | ")
    if (entered.size != task.expected.size) return 1
    fun letters(value: String) = Normalizer.normalize(keyboardAnswerKey(value,true),Normalizer.Form.NFD)
        .filterNot { it in "\u0300\u0301\u0304\u030c" }
    if (entered.zip(task.expected).any { (a,b) -> letters(a) != letters(b) }) return 1
    return -entered.zip(task.expected).count { (a,b) -> keyboardAnswerKey(a,true) != keyboardAnswerKey(b,true) }.coerceAtLeast(1)
}

/** Alternate the available keyboard phrase with the existing assembly/chain sequence. */
internal fun selectDedicatedPhraseExercise(preferred: ExerciseType, keyboardAvailable: Boolean,
    lastWasKeyboard: Boolean, retry: ExerciseType? = null, previous: ExerciseType? = null): ExerciseType = when {
    retry == ExerciseType.KEYBOARD_PHRASE && keyboardAvailable -> retry
    retry != null -> ExerciseType.SENTENCE_ORDER
    keyboardAvailable && !lastWasKeyboard && previous != ExerciseType.KEYBOARD_PHRASE -> ExerciseType.KEYBOARD_PHRASE
    else -> preferred
}
