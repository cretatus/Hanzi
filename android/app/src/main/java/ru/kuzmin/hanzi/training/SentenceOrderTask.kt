package ru.kuzmin.hanzi.training

import kotlin.random.Random

/** Accelerate gaps by the successful assembly streak, but require the full-assembly stage. */
fun sentenceOrderLevelAfterAnswer(level: Int, wordCount: Int, correct: Boolean, correctStreak: Int = 1): Int {
    val fullAssemblyLevel = (wordCount - 3).coerceAtLeast(0)
    val maximum = fullAssemblyLevel + 5
    val current = level.coerceIn(0, maximum)
    if (!correct) return (current - 2).coerceAtLeast(0)
    // Distractors still grow one at a time, only after a successful full assembly.
    if (current >= fullAssemblyLevel) return (current + 1).coerceAtMost(maximum)
    return (current.toLong() + correctStreak.coerceAtLeast(1).toLong())
        .coerceAtMost(fullAssemblyLevel.toLong()).toInt()
}

fun shouldMatchAfterSentence(correct: Boolean, correctionAttempt: Boolean) = !correct || !correctionAttempt

/** One entry per phrase; an error retains the head until the correction succeeds. */
fun <T> advanceNewPhraseQueue(queue: List<T>, correct: Boolean, fullAssembly: Boolean, phraseId: (T) -> Long): List<T> {
    val current = queue.firstOrNull() ?: return emptyList()
    val tail = queue.drop(1).filter { phraseId(it) != phraseId(current) }
    return when {
        !correct -> listOf(current) + tail
        fullAssembly -> tail
        else -> tail + current
    }
}

/** Original punctuation belongs to positions, not to the chosen word buttons. */
fun sentenceOrderSeparators(source: String, words: List<String>): List<String> {
    var offset = 0
    return words.map { word ->
        val start = source.indexOf(word, offset)
        if (start < offset) "" else source.substring(offset, start).also { offset = start + word.length }
    } + source.substring(offset)
}

/** One immutable task: random gaps and buttons must not change during an answer. */
data class SentenceOrderTask(
    val words: List<String>,
    val missingIndices: Set<Int>,
    val tokens: List<String>,
    val sourceText: String,
) {
    val answerSize: Int get() = missingIndices.size
    val isFullAssembly: Boolean get() = answerSize == words.size
    val hasDistractors: Boolean get() = tokens.size > answerSize
    /** No invisible extra levels when the known vocabulary cannot supply distractors. */
    val difficultyLevel: Int get() = (answerSize - minOf(3, words.size)).coerceAtLeast(0) + (tokens.size - answerSize).coerceIn(0, 5)
    val missingWords: Set<String> get() = missingIndices.mapTo(mutableSetOf()) { words[it] }
    val correctTokens: List<String> get() = words.mapIndexed { index, word -> "$index|$word" }

    /** Button identities are used only to prevent reusing the same button. */
    fun completedTokens(chosen: List<String>): List<String> {
        var next = 0
        return correctTokens.mapIndexed { index, token ->
            if (index in missingIndices) chosen.getOrNull(next++) ?: "$index|_" else token
        }
    }

    fun isCorrect(chosen: List<String>): Boolean =
        chosen.size == answerSize && chosen.distinct().size == chosen.size && chosen.all { it in tokens } &&
            completedTokens(chosen).joinToString("") { it.substringAfter('|') } == words.joinToString("")

    /** Keep punctuation and fixed words while filling gaps from left to right. */
    fun template(chosen: List<String>): String = buildString {
        val completed = completedTokens(chosen)
        var offset = 0
        words.forEachIndexed { index, word ->
            val start = sourceText.indexOf(word, offset)
            if (start >= offset) {
                append(sourceText.substring(offset, start))
                val value = completed[index].substringAfter('|')
                append(if (index in missingIndices && chosen.size <= missingIndices.count { it < index }) "[_]" else value)
                offset = start + word.length
            } else {
                append(completed[index].substringAfter('|'))
            }
        }
        append(sourceText.substring(offset))
    }
}

fun makeSentenceOrderTask(
    words: List<String>,
    targetWord: String,
    streak: Int,
    distractorWords: List<String>,
    sourceText: String = words.joinToString(""),
    random: Random = Random.Default,
): SentenceOrderTask {
    require(words.size >= 2 && words.all { it.isNotBlank() })
    val targetIndices = words.indices.filter { words[it] == targetWord }
    require(targetIndices.isNotEmpty()) { "The current word must occur as a whole task token" }
    val safeStreak = streak.coerceAtLeast(0)
    val gapCount = (3L + safeStreak).coerceAtMost(words.size.toLong()).toInt()
    val required = targetIndices.random(random)
    val missing = (listOf(required) + words.indices.filter { it != required }.shuffled(random)
        .take(gapCount - 1)).toSet()
    // First solve all N gaps, then start adding distractors on the next attempt.
    val extraCount = (safeStreak.toLong() - (words.size - 3).coerceAtLeast(0)).coerceIn(0, 5).toInt()
    val extra = distractorWords.filter { it.isNotBlank() && it !in words }.distinct()
        .shuffled(random).take(extraCount).mapIndexed { index, word -> "x$index|$word" }
    val answerTokens = words.mapIndexedNotNull { index, word -> if (index in missing) "$index|$word" else null }
    return SentenceOrderTask(words, missing, (answerTokens + extra).shuffled(random), sourceText)
}

/** Preserve the original number of blanks and the anchor; prefer distinct indebted words. */
fun SentenceOrderTask.prioritizeDebtWords(targetWord: String, debtWords: Set<String>, random: Random = Random.Default): SentenceOrderTask {
    val anchor = missingIndices.firstOrNull { words[it] == targetWord } ?: return this
    val chosen = mutableListOf(anchor)
    val preferred = words.indices.filter { it != anchor && words[it] in debtWords && words[it] != targetWord }
        .shuffled(random).distinctBy { words[it] }
    chosen += preferred.take((answerSize - chosen.size).coerceAtLeast(0))
    chosen += missingIndices.filter { it !in chosen }.shuffled(random).take((answerSize - chosen.size).coerceAtLeast(0))
    chosen += words.indices.filter { it !in chosen }.shuffled(random).take((answerSize - chosen.size).coerceAtLeast(0))
    val selected = chosen.toSet()
    val distractors = tokens.filter { it.startsWith("x") }
    val answers = words.mapIndexedNotNull { i, word -> if (i in selected) "$i|$word" else null }
    return copy(missingIndices = selected, tokens = (answers + distractors).shuffled(random))
}

