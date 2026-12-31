package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.cardReadingKey

internal data class SpokenReadingScore(
    val matched: Int,
    val expectedCount: Int,
    val recognizedCount: Int,
    val edits: Int,
) {
    private val width get() = maxOf(expectedCount, recognizedCount)
    val percent: Int get() = (width - edits) * 100 / width
    // A teaching rule. This is not a calibrated measure of intelligibility.
    val accepted: Boolean get() = if (expectedCount <= 3) edits == 0 else edits * 5 <= width
}

/** Match ordered syllable bases. Missing and extra sounds both count as edits. */
internal fun scoreSpokenReading(expected: List<String?>, recognized: List<String?>): SpokenReadingScore? {
    fun List<String?>.keys() = map { it?.let(::cardReadingKey)?.takeIf(String::isNotEmpty) }
    val target = expected.keys()
    if (target.none { it != null }) return null
    val heard = recognized.keys()
    val edits = IntArray(heard.size + 1) { it }
    val matches = IntArray(heard.size + 1)
    for (i in target.indices) {
        var diagonalEdits = edits[0]
        var diagonalMatches = matches[0]
        edits[0] = i + 1
        for (j in heard.indices) {
            val same = target[i] != null && target[i] == heard[j]
            val substitution = diagonalEdits + if (same) 0 else 1
            val insertion = edits[j] + 1
            val deletion = edits[j + 1] + 1
            val best = minOf(substitution, insertion, deletion)
            val bestMatches = maxOf(
                if (best == substitution) diagonalMatches + if (same) 1 else 0 else -1,
                if (best == insertion) matches[j] else -1,
                if (best == deletion) matches[j + 1] else -1,
            )
            diagonalEdits = edits[j + 1]
            diagonalMatches = matches[j + 1]
            edits[j + 1] = best
            matches[j + 1] = bestMatches
        }
    }
    return SpokenReadingScore(matches.last(), target.size, heard.size, edits.last())
}
