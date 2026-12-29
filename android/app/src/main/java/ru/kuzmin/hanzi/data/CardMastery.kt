package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.loadWritingCharacters
import ru.kuzmin.hanzi.training.canBuildToneExercise
import ru.kuzmin.hanzi.training.phraseAssemblyCardKey
import ru.kuzmin.hanzi.training.translationExerciseAvailable

/** Derived from the existing answer history, phrase progress and shared writing progress. */
internal data class CardMastery(val earned: Int, val total: Int, val unfinishedTypes: Set<ExerciseType>,
    val unfinishedPhraseIds: Set<Long> = emptySet(),
    val exerciseResults: Map<ExerciseType, Boolean?> = emptyMap(),
    val strokePoints: Int = 0, val strokeTotal: Int = 0,
    val countedTypes: Set<ExerciseType>? = null) {
    val complete: Boolean get() = earned == total
    val percent: Int get() = if (total == 0) 100 else (earned.toLong() * 100 / total).toInt().coerceIn(0, 100)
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
    if (ru.kuzmin.hanzi.canBuildToneGrid(card,consolidationContext)) {
        types += ExerciseType.HANZI_TO_TONES
        if (toneGridUnlocked(cardId) && ru.kuzmin.hanzi.canBuildToneGrid(card,consolidationContext)) types += ExerciseType.HANZI_TO_TONE_GRID
    }
    if (ru.kuzmin.hanzi.training.canAssembleWord(cardHanziKey(card.hanzi))) types += ExerciseType.WORD_ASSEMBLY
    if (writing.isNotEmpty()) types += ExerciseType.WRITE_HANZI
    if (phrases.isNotEmpty()) types += setOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS)
    if (phrases.any { translationExerciseAvailable(it.translation) }) types += ExerciseType.SENTENCE_TRANSLATION
    phrases.forEach { phrase ->
        val prepared = phrase.exerciseData.keys + phrase.cardExerciseData[phraseAssemblyCardKey(card)].orEmpty().keys
        types += prepared.intersect(phrase.exerciseTypes)
    }
    types += consolidationCache.masteryTypes[cardId].orEmpty().intersect(ru.kuzmin.hanzi.training.keyboardTypes + ExerciseType.HANZI_COMPONENTS + ExerciseType.SENTENCE_WRITING)
    val results = readableDatabase.rawQuery("""
        SELECT a.exercise_type, a.is_correct FROM training_answers a
        JOIN (SELECT MAX(id) id FROM training_answers WHERE card_id=? GROUP BY exercise_type) last ON last.id=a.id
    """.trimIndent(), arrayOf(cardId.toString())).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1) != 0) }
    }.toMutableMap()
    pendingAnswer?.let { (type, correct) -> results[type.name] = correct }
    if (preview != null && !(preview.type == ExerciseType.WRITE_HANZI && preview.writingCredit < 0))
        results[preview.type.name] = preview.correct
    val visibleTypes = types.toSet()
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
    val displayedResults = visibleTypes.associateWith { results[it.name] }.toMutableMap()
    if (ExerciseType.WRITE_HANZI in visibleTypes) {
        val savedDrawing = readableDatabase.rawQuery("SELECT last_writing_result FROM card_progress WHERE card_id=?",
            arrayOf(cardId.toString())).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
        when {
            preview?.type == ExerciseType.WRITE_HANZI -> displayedResults[ExerciseType.WRITE_HANZI] = preview.correct && preview.writingCredit > 0
            savedDrawing >= 0 -> displayedResults[ExerciseType.WRITE_HANZI] = savedDrawing == 1
            else -> displayedResults[ExerciseType.WRITE_HANZI] = null // Older versions did not record every hinted drawing per card.
        }
    }
    val incompletePhrases = phrases.filter { it.id !in finishedPhrases }.mapTo(mutableSetOf()) { it.id }
    return CardMastery(types.size - unfinished.size + strokePoints + phrases.size - incompletePhrases.size,
        types.size + strokeTotal + phrases.size, unfinished,incompletePhrases,
        displayedResults, strokePoints, strokeTotal, types.toSet())
}
