package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.WritingPromptSource

fun ExerciseType.isSpokenPinyinPrompt(): Boolean =
    this == ExerciseType.PINYIN_TO_HANZI || this == ExerciseType.PINYIN_TO_TRANSLATION

fun ExerciseType.hasSpokenPrompt(writingSource: WritingPromptSource? = null): Boolean =
    isSpokenPinyinPrompt() || this == ExerciseType.AUDIO_TO_HANZI || this == ExerciseType.AUDIO_TO_TRANSLATION ||
        writingSource == WritingPromptSource.AUDIO

data class SpeechPart(val text: String, val volume: Float, val flush: Boolean, val warmup: Boolean = false)

/** A fixed, two-syllable silent lead-in, independent of the requested text length. */
fun speechPlaybackPlan(text: String, warmupEnabled: Boolean): List<SpeechPart> {
    if (text.isBlank()) return emptyList()
    return if (warmupEnabled) listOf(SpeechPart("啊啊", 0f, true, true), SpeechPart(text, 1f, false))
    else listOf(SpeechPart(text, 1f, true))
}
