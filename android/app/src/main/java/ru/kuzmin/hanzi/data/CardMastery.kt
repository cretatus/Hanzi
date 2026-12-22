package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.loadWritingCharacters
import ru.kuzmin.hanzi.training.canBuildToneExercise
import ru.kuzmin.hanzi.training.phraseAssemblyCardKey
import ru.kuzmin.hanzi.training.translationWords

/** Derived from the existing answer history, phrase progress and shared writing progress. */
internal data class CardMastery(val earned: Int, val total: Int, val unfinishedTypes: Set<ExerciseType>,
    val unfinishedPhraseIds: Set<Long> = emptySet()) {
    val complete: Boolean get() = earned == total
}

internal data class MasteryPreview(val type: ExerciseType, val correct: Boolean, val phraseId: Long? = null,
    val fullAssembly: Boolean = false, val writingHanzi: String? = null, val writingCredit: Int = 1)

internal fun writingMastery(progress: WritingProgress, total: Int): Int = when {
    progress.masteryStrokes >= 0 -> progress.masteryStrokes.coerceIn(0, total)
    progress.fullDrawingCorrect -> total
    else -> (progress.requiredTailStrokes - 1).coerceIn(0, total)
}

internal fun writingMasteryAfterAnswer(progress: WritingProgress, total: Int, correct: Boolean): Int =
    if (correct) progress.requiredTailStrokes.coerceIn(1, total)
    else (writingMastery(progress, total) - 1).coerceAtLeast(0)

internal fun HanziDatabase.cachedCardMastery(cardId: Long): CardMastery {
    // Never publish uncommitted answer data: a later rollback must not leave
    // a mastery result in the shared cache.
    if (readableDatabase.inTransaction()) return cardMastery(cardId)
    val revision = consolidationCache.revision
    consolidationCache.masteries[cardId]?.takeIf { it.first == revision }?.let { return it.second }
    return cardMastery(cardId).also { consolidationCache.masteries[cardId] = revision to it }
}

internal fun HanziDatabase.setMasteryTypes(cardId: Long, types: Set<ExerciseType>) {
    if(consolidationCache.masteryTypes.put(cardId,types) != types) consolidationCache.masteries.remove(cardId)
}

internal fun HanziDatabase.cardMastery(cardId: Long, pendingAnswer: Pair<ExerciseType, Boolean>? = null,
    preview: MasteryPreview? = null): CardMastery {
    val card = getCardsByIds(listOf(cardId)).singleOrNull() ?: return CardMastery(0, 0, emptySet())
    val phrases = consolidationPlan(cardId).availablePhrases.distinctBy { it.id }
    val characters = consolidationCache.characters ?: loadWritingCharacters(consolidationContext)
        .associateBy { it.hanzi }.also { consolidationCache.characters = it }
    val writing = card.hanzi.map(Char::toString).distinct().mapNotNull(characters::get)
    val types = mutableSetOf(
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN,
        ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.PINYIN_TO_HANZI,
        ExerciseType.PINYIN_TO_TRANSLATION, ExerciseType.TRANSLATION_TO_PINYIN,
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION,
        ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH,
    )
    if (canBuildToneExercise(card.pinyin)) types += ExerciseType.HANZI_TO_TONES
    if (writing.isNotEmpty()) types += ExerciseType.WRITE_HANZI
    if (phrases.isNotEmpty()) types += ExerciseType.SENTENCE_ORDER
    if (phrases.any { translationWords(it.translation).size >= 2 }) types += ExerciseType.SENTENCE_TRANSLATION
    phrases.forEach { phrase ->
        val prepared = phrase.exerciseData.keys + phrase.cardExerciseData[phraseAssemblyCardKey(card)].orEmpty().keys
        types += prepared.intersect(phrase.exerciseTypes)
    }
    val results = readableDatabase.rawQuery("""
        SELECT a.exercise_type, a.is_correct FROM training_answers a
        JOIN (SELECT MAX(id) id FROM training_answers WHERE card_id=? GROUP BY exercise_type) last ON last.id=a.id
    """.trimIndent(), arrayOf(cardId.toString())).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1) != 0) }
    }.toMutableMap()
    pendingAnswer?.let { (type, correct) -> results[type.name] = correct }
    if (preview != null && !(preview.type == ExerciseType.WRITE_HANZI && preview.writingCredit < 0))
        results[preview.type.name] = preview.correct
    // Keep already earned points, while unavailable unfinished tasks cannot hold a timer.
    consolidationCache.masteryTypes[cardId]?.let { available -> types.retainAll(available + types.filter { results[it.name] == true }) }
    val unfinished = types.filterTo(mutableSetOf()) { results[it.name] != true }
    val finishedPhrases = readableDatabase.rawQuery("""
        SELECT l.phrase_id FROM dictionary_phrase_cards l
        JOIN phrase_order_progress p ON p.phrase_id=l.phrase_id
        WHERE l.card_id=? AND p.full_assembly_correct=1
    """.trimIndent(), arrayOf(cardId.toString())).use { c ->
        buildSet { while (c.moveToNext()) add(c.getLong(0)) }.toMutableSet()
    }
    if (preview?.type == ExerciseType.SENTENCE_ORDER && preview.phraseId != null) {
        if (!preview.correct) finishedPhrases.remove(preview.phraseId)
        else if (preview.fullAssembly) finishedPhrases.add(preview.phraseId)
    }
    val phrasePoints = phrases.count { it.id in finishedPhrases }
    val strokeTotal = writing.sumOf { it.strokes.size }
    val strokePoints = writing.sumOf { character ->
        val progress = getWritingProgress(character.hanzi)
        val matchingPreview = preview?.takeIf { it.type == ExerciseType.WRITE_HANZI && it.writingHanzi == character.hanzi }
        when {
            matchingPreview == null -> writingMastery(progress, character.strokes.size)
            else -> writingMasteryAfterAnswer(progress, character.strokes.size,
                matchingPreview.correct && matchingPreview.writingCredit > 0)
        }
    }
    return CardMastery(types.size - unfinished.size + phrasePoints + strokePoints,
        types.size + phrases.size + strokeTotal, unfinished,phrases.filter { it.id !in finishedPhrases }.mapTo(mutableSetOf()) { it.id })
}
