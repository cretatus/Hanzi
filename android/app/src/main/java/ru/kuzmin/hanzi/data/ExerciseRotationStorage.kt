package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.RotationAnswer
import ru.kuzmin.hanzi.training.RotationEvent
import ru.kuzmin.hanzi.training.rotationOrdinals

internal data class RotationHistory(val answers: List<RotationAnswer>, val currentOrdinal: Long)

internal fun HanziDatabase.toneGridUnlocked(cardId: Long): Boolean = readableDatabase.rawQuery(
    "SELECT is_correct FROM training_answers WHERE card_id=? AND exercise_type='HANZI_TO_TONES' ORDER BY id DESC",
    arrayOf(cardId.toString()),
).use { cursor -> ru.kuzmin.hanzi.training.toneGridUnlocked(buildList { while(cursor.moveToNext()) add(cursor.getInt(0)!=0) }) }

/** A success belongs to a single card cycle; content keys survive dictionary ID changes. */
internal fun HanziDatabase.assemblyCycleSuccesses(card: HanziCard, cycle: Long): Set<String> {
    val value = studyValue("assembly-cycle:" + rotationAnchorKey(card)) ?: return emptySet()
    return runCatching {
        val json = org.json.JSONObject(value)
        if (json.optLong("cycle", -1L) != cycle) emptySet() else {
            val phrases = json.getJSONArray("phrases")
            (0 until phrases.length()).mapTo(mutableSetOf()) { phrases.getString(it) }
        }
    }.getOrDefault(emptySet())
}

internal fun HanziDatabase.recordAssemblyCycleSuccess(card: HanziCard, cycle: Long, phrase: DictionaryPhrase) {
    val phrases = assemblyCycleSuccesses(card, cycle) + phraseContentKey(phrase.content)
    saveStudyValue("assembly-cycle:" + rotationAnchorKey(card), org.json.JSONObject()
        .put("cycle", cycle).put("phrases", org.json.JSONArray(phrases.toList())).toString())
}

/** Stable across backup imports that assign a different numeric card ID. */
internal fun rotationAnchorKey(card: HanziCard): String = java.util.Base64.getUrlEncoder().withoutPadding()
    .encodeToString((cardHanziKey(card.hanzi) + "\u0000" + cardReadingKey(card.pinyin)).toByteArray(Charsets.UTF_8))

internal fun HanziDatabase.lastGuidedWritingCharacter(card: HanziCard): String? =
    studyValue("guided-writing:" + rotationAnchorKey(card))

internal fun HanziDatabase.recordGuidedWritingCharacter(card: HanziCard, hanzi: String) {
    saveStudyValue("guided-writing:" + rotationAnchorKey(card), hanzi)
}

/** Record actual presentations without changing answer counters. Stable keys survive backup imports. */
internal fun HanziDatabase.recordTrainingPresentation(cards: Collection<HanziCard>) {
    val now = consolidationNow()
    cards.distinctBy { it.id }.forEach { card ->
        saveStudyValue("training-seen:" + rotationAnchorKey(card), now.toString())
    }
}

/** Historical answers and boards also count, including progress made before this setting existed. */
internal fun HanziDatabase.trainingLastSeen(ids: List<Long>): Map<Long, Long> {
    val answered = getMatchingLastSeen(ids)
    return getCardsByIds(ids).associate { card ->
        card.id to maxOf(answered[card.id] ?: 0L,
            studyValue("training-seen:" + rotationAnchorKey(card))?.toLongOrNull() ?: 0L)
    }
}

/** Reuses exported answer history. Shared records from one question count as one attempt. */
internal fun HanziDatabase.rotationHistory(cardId: Long): RotationHistory {
    val db = readableDatabase
    data class Row(val id: Long, val card: Long, val type: String, val correct: Boolean,
        val time: Long, val key: String)
    fun rows(sql: String, args: Array<String>? = null): List<Row> = db.rawQuery(sql, args).use { c ->
        buildList { while (c.moveToNext()) add(Row(c.getLong(0), c.getLong(1), c.getString(2),
            c.getInt(3) != 0, c.getLong(4), c.getString(5))) }
    }
    val recent = rows("""SELECT id,card_id,exercise_type,is_correct,answered_at,attempt_key FROM training_answers
        WHERE exercise_type != 'CHOICE_CONFUSION' ORDER BY id DESC LIMIT 1200""").asReversed()
    val byCard = rows("""SELECT id,card_id,exercise_type,is_correct,answered_at,attempt_key FROM training_answers
        WHERE card_id=? ORDER BY id DESC""", arrayOf(cardId.toString())).asReversed()
    val ordinals = rotationOrdinals(recent.map { RotationEvent(it.id, it.type, it.key) })
    val firstId = recent.firstOrNull()?.id ?: 0L
    val anchorTag = getCardsByIds(listOf(cardId)).singleOrNull()?.let { "-anchor-" + rotationAnchorKey(it) }
    val answers = byCard.mapNotNull { row ->
        val type = runCatching { ExerciseType.valueOf(row.type) }.getOrNull() ?: return@mapNotNull null
        val independent = when {
            row.key.startsWith("context-") -> anchorTag != null && row.key.endsWith(anchorTag)
            row.key.startsWith("phrase-") -> false
            else -> true
        }
        RotationAnswer(type, row.correct, row.time, ordinals.byId[row.id] ?: (row.id - firstId), independent)
    }
    return RotationHistory(answers, ordinals.current)
}
