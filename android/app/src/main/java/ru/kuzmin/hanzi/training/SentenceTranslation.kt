package ru.kuzmin.hanzi.training

import java.util.Locale
import kotlin.random.Random

const val TRANSLATION_REPEAT_DELAY_MILLIS = 24L * 60 * 60 * 1000

fun translationRepeatAvailable(lastSuccessAt: Long, now: Long): Boolean =
    lastSuccessAt <= 0 || now >= lastSuccessAt && now - lastSuccessAt >= TRANSLATION_REPEAT_DELAY_MILLIS

fun translationWords(text: String): List<String> =
    Regex("[\\p{L}\\p{M}\\p{N}]+(?:-[\\p{L}\\p{M}\\p{N}]+)*")
        .findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()

/** Count words in the Russian translation, not in the original Chinese text. */
fun translationExerciseAvailable(translation: String): Boolean = translationWords(translation).size in 5..10

private const val TRANSLATION_DISTRACTORS = 5
private val fallbackTranslationWords = listOf(
    "человек", "друг", "семья", "город", "улица", "дом", "школа", "работа", "магазин", "машина",
    "дорога", "книга", "время", "утро", "вечер", "сегодня", "завтра", "вчера", "вода", "чай",
    "еда", "яблоко", "музыка", "погода", "китайский", "хороший", "большой", "маленький", "новый", "старый",
    "красивый", "интересный", "быстро", "медленно", "вместе", "рядом", "здесь", "там", "часто", "иногда",
    "читать", "писать", "смотреть", "слушать", "говорить", "думать", "знать", "любить", "гулять", "отдыхать",
)

fun makeTranslationTask(translation: String, localTranslations: List<String>,
    commonTranslations: () -> List<String>, random: Random = Random.Default): SentenceOrderTask {
    val words = translationWords(translation)
    require(words.size >= 2)
    val needed = TRANSLATION_DISTRACTORS
    val excluded = words.toSet()
    val distractors = localTranslations.flatMap(::translationWords).filter { it !in excluded }.distinct().shuffled(random)
        .take(needed).toMutableList()
    if (distractors.size < needed) distractors += commonTranslations().flatMap(::translationWords)
        .filter { it !in excluded && it !in distractors }.distinct().shuffled(random).take(needed - distractors.size)
    if (distractors.size < needed) distractors += fallbackTranslationWords
        .filter { it !in excluded && it !in distractors }.shuffled(random).take(needed - distractors.size)
    return SentenceOrderTask(words, words.indices.toSet(),
        (words + distractors).mapIndexed { index, word -> "$index|$word" }.shuffled(random), words.joinToString(" "))
}

fun translationAnswerIsCorrect(task: SentenceOrderTask, chosen: List<String>): Boolean =
    chosen.size == task.answerSize && chosen.distinct().size == chosen.size && chosen.all { it in task.tokens } &&
        chosen.map { it.substringAfter('|') } == task.words
