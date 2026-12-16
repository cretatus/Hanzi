package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.WritingProgress

/** Largest remaining learning gap first; fully practised characters cannot starve new ones. */
internal fun selectWritingCharacter(characters: List<String>, progress: (String) -> WritingProgress,
    totalStrokes: (String) -> Int): String = characters.distinct().map { it to progress(it) }
    .sortedWith(compareByDescending<Pair<String, WritingProgress>> {
        val total = totalStrokes(it.first).coerceAtLeast(1)
        total - it.second.requiredTailStrokes.coerceIn(1, total)
    }.thenBy { it.second.lastPracticedAt }).first().first
