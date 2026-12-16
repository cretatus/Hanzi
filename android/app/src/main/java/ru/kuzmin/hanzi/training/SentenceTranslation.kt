package ru.kuzmin.hanzi.training

import java.util.Locale
import kotlin.random.Random

const val TRANSLATION_REPEAT_DELAY_MILLIS = 24L * 60 * 60 * 1000

fun translationRepeatAvailable(lastSuccessAt: Long, now: Long): Boolean =
    lastSuccessAt <= 0 || now >= lastSuccessAt && now - lastSuccessAt >= TRANSLATION_REPEAT_DELAY_MILLIS

fun translationWords(text: String): List<String> =
    Regex("[\\p{L}\\p{M}\\p{N}]+(?:-[\\p{L}\\p{M}\\p{N}]+)*")
        .findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()

fun translationDistractorLimit(wordCount: Int): Int = maxOf(5, wordCount / 2)

fun translationLevelAfterAnswer(level: Int, wordCount: Int, correct: Boolean): Int =
    (level.coerceIn(0, translationDistractorLimit(wordCount)) + if (correct) 1 else -1)
        .coerceIn(0, translationDistractorLimit(wordCount))

fun makeTranslationTask(translation: String, level: Int, localTranslations: List<String>,
    commonTranslations: () -> List<String>, random: Random = Random.Default): SentenceOrderTask {
    val words = translationWords(translation)
    require(words.size >= 2)
    val needed = level.coerceIn(0, translationDistractorLimit(words.size))
    val excluded = words.toSet()
    val distractors = localTranslations.flatMap(::translationWords).filter { it !in excluded }.distinct().shuffled(random)
        .take(needed).toMutableList()
    if (distractors.size < needed) distractors += commonTranslations().flatMap(::translationWords)
        .filter { it !in excluded && it !in distractors }.distinct().shuffled(random).take(needed - distractors.size)
    return SentenceOrderTask(words, words.indices.toSet(),
        (words + distractors).mapIndexed { index, word -> "$index|$word" }.shuffled(random), words.joinToString(" "))
}

fun translationAnswerIsCorrect(task: SentenceOrderTask, chosen: List<String>): Boolean =
    chosen.size == task.answerSize && chosen.distinct().size == chosen.size && chosen.all { it in task.tokens } &&
        chosen.map { it.substringAfter('|') } == task.words
