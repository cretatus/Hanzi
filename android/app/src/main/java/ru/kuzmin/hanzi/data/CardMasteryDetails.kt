package ru.kuzmin.hanzi.data

internal data class MasteryPhraseDetail(
    val phrase: DictionaryPhrase,
    val dictionaryName: String,
    val lastCorrect: Boolean?,
    val completed: Boolean,
    val exerciseResults: Map<ExerciseType, Boolean?> = emptyMap(),
    val difficultyLevel: Int = 0,
    val keyboardGapCount: Int = 1,
)

internal fun HanziDatabase.masteryExerciseProgress(cardId: Long, preview: MasteryPreview? = null): Map<ExerciseType, String> {
    val card = getCardsByIds(listOf(cardId)).singleOrNull() ?: return emptyMap()
    return buildMap {
        toneSyllableMastery(card)?.let { (completed,total) ->
            put(ExerciseType.HANZI_TO_TONES, "слоги $completed/$total")
            put(ExerciseType.HANZI_TO_TONE_GRID, "уровень ${toneGridMasteryLevel(card)}/2")
        }
        listOf(ExerciseType.KEYBOARD_HANZI,ExerciseType.KEYBOARD_PINYIN).forEach { type ->
            val task = keyboardWordQuestion(card,type).keyboardWordTask ?: return@forEach
            val level = if (preview?.type == type) ru.kuzmin.hanzi.training.nextKeyboardWordLevel(task.level,task.units.size,preview.correct)
                else task.level
            put(type, "уровень $level/${task.units.size + 1}")
        }
    }
}

private fun phraseResultKey(phraseId: Long, type: ExerciseType) = "phrase-result:$phraseId:${type.name}"

internal fun HanziDatabase.recordPhraseExerciseResult(phraseId: Long, type: ExerciseType, correct: Boolean) {
    saveStudyValue(phraseResultKey(phraseId, type), if (correct) "1" else "0")
}

internal fun HanziDatabase.masteryPhraseDetails(cardId: Long, preview: MasteryPreview? = null): List<MasteryPhraseDetail> {
    val phrases = consolidationPlan(cardId).availablePhrases.distinctBy { it.id }
    if (phrases.isEmpty()) return emptyList()
    val names = readableDatabase.rawQuery("SELECT id,name FROM card_sets", null).use { cursor ->
        buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getString(1)) }
    }
    val results = phrases.map { it.id }.chunked(800).flatMap { ids ->
        readableDatabase.rawQuery("""SELECT phrase_id,last_assembly_result,correct_streak,full_assembly_last_success_at,full_assembly_correct,difficulty_level,keyboard_gap_count
            FROM phrase_order_progress WHERE phrase_id IN (${ids.joinToString(",") { "?" }})""",
            ids.map(Long::toString).toTypedArray()).use { cursor -> buildList {
                while (cursor.moveToNext()) {
                    val result = when {
                        cursor.getInt(1) == 1 -> true
                        cursor.getInt(1) == 0 -> false
                        cursor.getInt(2) > 0 -> true
                        cursor.getInt(4) == 1 -> true
                        cursor.getLong(3) > 0 -> false
                        else -> null
                    }
                    add(cursor.getLong(0) to Triple(result,cursor.getInt(5),cursor.getInt(6)))
                }
            } }
    }.toMap()
    val phraseTypes = listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS, ExerciseType.SENTENCE_WRITING,
        ExerciseType.SENTENCE_TRANSLATION, ExerciseType.KEYBOARD_PHRASE, ExerciseType.SENTENCE_GAP,
        ExerciseType.SENTENCE_MATCH, ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION,
        ExerciseType.CONFUSABLE_WORDS, ExerciseType.SENTENCE_ERROR)
    val keys = phrases.flatMap { phrase -> phraseTypes.map { "study:" + phraseResultKey(phrase.id, it) } }.distinct()
    val stored = keys.chunked(800).flatMap { chunk ->
        readableDatabase.rawQuery("SELECT key,value FROM application_settings WHERE key IN (${chunk.joinToString(",") { "?" }})",
            chunk.toTypedArray()).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) } }
    }.toMap()
    val completed = getFullAssemblyPhraseIds().toMutableSet()
    if (preview?.type == ExerciseType.SENTENCE_ORDER && preview.phraseId != null) {
        if (!preview.correct) completed.remove(preview.phraseId)
        else if (preview.fullAssembly) completed.add(preview.phraseId)
    }
    return phrases.map { phrase ->
        val pending = preview?.takeIf { it.type == ExerciseType.SENTENCE_ORDER && it.phraseId == phrase.id }
        val saved = results[phrase.id]
        val details = phraseTypes.associateWith { type ->
            preview?.takeIf { it.phraseId == phrase.id && it.type == type }?.correct
                ?: stored["study:" + phraseResultKey(phrase.id,type)]?.let { it == "1" }
                ?: if (type == ExerciseType.SENTENCE_ORDER) saved?.first else null
        }
        MasteryPhraseDetail(phrase, names[phrase.setId].orEmpty(), pending?.correct ?: saved?.first,
            phrase.id in completed, details, saved?.second ?: 0, (saved?.third ?: 1).coerceAtLeast(1))
    }
}
