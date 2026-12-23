package ru.kuzmin.hanzi.data

internal data class MasteryPhraseDetail(
    val phrase: DictionaryPhrase,
    val dictionaryName: String,
    val lastCorrect: Boolean?,
    val completed: Boolean,
)

internal fun HanziDatabase.masteryPhraseDetails(cardId: Long, preview: MasteryPreview? = null): List<MasteryPhraseDetail> {
    val phrases = consolidationPlan(cardId).availablePhrases
    if (phrases.isEmpty()) return emptyList()
    val names = readableDatabase.rawQuery("SELECT id,name FROM card_sets", null).use { cursor ->
        buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getString(1)) }
    }
    val results = phrases.map { it.id }.chunked(800).flatMap { ids ->
        readableDatabase.rawQuery("""SELECT phrase_id,last_assembly_result,correct_streak,full_assembly_last_success_at,full_assembly_correct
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
                    add(cursor.getLong(0) to result)
                }
            } }
    }.toMap()
    val completed = getFullAssemblyPhraseIds().toMutableSet()
    if (preview?.type == ExerciseType.SENTENCE_ORDER && preview.phraseId != null) {
        if (!preview.correct) completed.remove(preview.phraseId)
        else if (preview.fullAssembly) completed.add(preview.phraseId)
    }
    return phrases.map { phrase ->
        val pending = preview?.takeIf { it.type == ExerciseType.SENTENCE_ORDER && it.phraseId == phrase.id }
        MasteryPhraseDetail(phrase, names[phrase.setId].orEmpty(), pending?.correct ?: results[phrase.id],
            phrase.id in completed)
    }
}
