package ru.kuzmin.hanzi

import android.content.Context
import android.icu.text.Transliterator
import android.os.Build
import java.text.Normalizer
import ru.kuzmin.hanzi.training.SpokenReadingScore
import ru.kuzmin.hanzi.training.scoreSpokenReading
import ru.kuzmin.hanzi.training.toneGridSyllables

internal data class SpeechReadingPrompt(val hanzi: String, val pinyin: String)

internal data class SpeechReadingFeedback(
    val hanzi: String,
    val pinyin: String,
    val score: SpokenReadingScore?,
)

private val pinyinToken = Regex("[\\p{IsLatin}\\p{M}]+[0-5]?")
private val hanziRun = Regex("\\p{IsHan}+")

private fun latinSyllables(text: String): List<String> =
    pinyinToken.findAll(Normalizer.normalize(text, Normalizer.Form.NFKC)).map { it.value }.toList()

internal fun evaluateSpokenReading(context: Context, prompt: SpeechReadingPrompt, recognized: String): SpeechReadingFeedback {
    val transliterator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        runCatching { Transliterator.getInstance("Han-Latin") }.getOrNull() else null
    val reference by lazy { ComponentData.load(context) }
    fun transcribe(text: String): List<String?> = hanziRun.findAll(text).flatMap { match ->
        val run = match.value
        val characters = run.codePoints().toArray().map { String(Character.toChars(it)) }
        val syllables = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            transliterator?.transliterate(run)?.let(::latinSyllables) else null
        (syllables?.takeIf { it.size == characters.size }
            ?: characters.map { reference[it]?.pinyin?.firstOrNull(String::isNotBlank) }).asSequence()
    }.toList()

    val expectedCount = hanziRun.findAll(prompt.hanzi).sumOf { it.value.codePointCount(0, it.value.length) }
    val readings = prompt.pinyin.split('/').mapNotNull { item ->
        val syllables = latinSyllables(item)
        when {
            syllables.isEmpty() -> null
            syllables.size == expectedCount -> syllables
            else -> toneGridSyllables(syllables.joinToString(""), expectedCount, ToneVoices.load(context).keys)
                ?.map { it.marked(it.correctTone) }
        }
    }.ifEmpty { listOf(transcribe(prompt.hanzi)) }
    val heard = transcribe(recognized)
    val score = readings.mapNotNull { scoreSpokenReading(it, heard) }
        .maxWithOrNull(compareBy<SpokenReadingScore> { it.accepted }.thenBy { it.percent }.thenBy { it.matched })
    val pinyin = if (heard.any { it != null }) heard.joinToString(" ") { it ?: "?" } else ""
    return SpeechReadingFeedback(recognized, pinyin, score)
}
