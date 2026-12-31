package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.WritingProgress
import ru.kuzmin.hanzi.data.cardHanziKey

/** Writing progress is shared per character, so repeat glyphs need only one guided task. */
internal fun firstLearningWritingCharacters(hanzi: String, available: Set<String>): List<String> =
    cardHanziKey(hanzi).map(Char::toString).distinct().filter { it in available }

/** After a writing mistake, practice targets the failed glyph before resuming rotation. */
internal fun guidedWritingCharacter(hanzi: String, failedGlyph: String?, previousGuided: String?, available: Set<String>): String? {
    val characters = firstLearningWritingCharacters(hanzi, available)
    if (characters.isEmpty()) return null
    return failedGlyph?.takeIf { it in characters } ?: nextGuidedWritingCharacter(hanzi, available, previousGuided)
}

/** Rotate only the supported distinct characters of this word, independently of other exercise types. */
internal fun nextGuidedWritingCharacter(hanzi: String, available: Set<String>, previous: String?): String? {
    val characters = firstLearningWritingCharacters(hanzi, available)
    if (characters.isEmpty()) return null
    return characters[(characters.indexOf(previous) + 1) % characters.size]
}

/** Largest remaining learning gap first; fully practised characters cannot starve new ones. */
internal fun selectWritingCharacter(characters: List<String>, progress: (String) -> WritingProgress,
    totalStrokes: (String) -> Int): String = characters.distinct().map { it to progress(it) }
    .sortedWith(compareByDescending<Pair<String, WritingProgress>> {
        val total = totalStrokes(it.first).coerceAtLeast(1)
        total - it.second.requiredTailStrokes.coerceIn(1, total)
    }.thenBy { it.second.lastPracticedAt }).first().first
