package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.RotationAnswer
import ru.kuzmin.hanzi.training.RotationEvent
import ru.kuzmin.hanzi.training.rotationOrdinals
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.cardToneSyllables

internal data class RotationHistory(val answers: List<RotationAnswer>, val currentOrdinal: Long)

private fun toneHistoryKey(card: HanziCard) = "tone-syllables:" + rotationAnchorKey(card)
private fun toneLevelKey(card: HanziCard) = "tone-grid-level:" + rotationAnchorKey(card)

private fun HanziDatabase.toneHistory(card: HanziCard, count: Int): List<ToneSyllableProgress> {
    val stored = studyValue(toneHistoryKey(card)).orEmpty().split(';')
    return List(count) { i -> stored.getOrNull(i)?.split(':')?.let {
        ToneSyllableProgress(it.firstOrNull()?.toLongOrNull() ?: 0L,it.getOrNull(1)=="1")
    } ?: ToneSyllableProgress() }
}

internal fun HanziDatabase.toneSyllableMastery(card: HanziCard): Pair<Int, Int>? {
    val count = cardToneSyllables(card,consolidationContext)?.size ?: return null
    if (count == 0) return null
    return toneHistory(card,count).count { it.successful } to count
}

internal fun HanziDatabase.toneGridMasteryLevel(card: HanziCard): Int =
    (studyValue(toneLevelKey(card))?.toIntOrNull() ?: 1).coerceIn(1,2)

internal fun HanziDatabase.toneEvidenceSince(card: HanziCard, after: Long): Pair<Boolean, Boolean> {
    val count = cardToneSyllables(card,consolidationContext)?.size ?: 0
    val entries = studyValue("cycle-tone-success:" + rotationAnchorKey(card)).orEmpty().split(',')
    val dates = entries.mapNotNull {
        val index = it.substringBefore(':').toIntOrNull()
        val time = it.substringAfter(':').toLongOrNull()
        if (index != null && time != null) index to time else null
    }.toMap()
    return (count > 0 && (0 until count).all { (dates[it] ?: 0L) > after }) to ((dates[-1] ?: 0L) > after)
}

internal fun HanziDatabase.toneGridUnlocked(cardId: Long): Boolean {
    val card = getCardsByIds(listOf(cardId)).firstOrNull() ?: return false
    val count = cardToneSyllables(card,consolidationContext)?.size ?: return false
    return toneCoverageComplete(toneHistory(card,count))
}

internal fun HanziDatabase.toneQuestion(card: HanziCard, type: ExerciseType, audio: Boolean, guided: Boolean = false): TrainingQuestion? {
    val syllables = cardToneSyllables(card,consolidationContext) ?: return null
    if (syllables.isEmpty()) return null
    val correct = syllables.joinToString(" ") { it.marked(it.correctTone) }
    return if (type == ExerciseType.HANZI_TO_TONES) {
        val index = nextToneSyllable(toneHistory(card,syllables.size)) ?: return null
        TrainingQuestion(card,type,card.hanzi,correct,singleToneOptions(syllables,index),toneSyllableIndex=index)
    } else {
        val level = if (guided && audio) 1 else if (!audio) 2 else studyValue(toneLevelKey(card))?.toIntOrNull()?.coerceIn(1,2) ?: 1
        TrainingQuestion(card,type,card.hanzi,correct,emptyList(),toneGridLevel=level,guidedToneGrid=guided)
    }
}

internal fun HanziDatabase.recordToneProgress(card: HanziCard, index: Int?, level: Int, correct: Boolean, now: Long) {
    if (correct && (index != null || level == 2)) {
        val key = "cycle-tone-success:" + rotationAnchorKey(card)
        val entry = (index ?: -1).toString() + ":"
        val previous = studyValue(key).orEmpty().split(',').filter { it.isNotBlank() && !it.startsWith(entry) }
        saveStudyValue(key, (previous + "$entry$now").joinToString(","))
    }
    if (index != null) {
        val count = cardToneSyllables(card,consolidationContext)?.size ?: return
        val history = toneHistory(card,count).toMutableList()
        if (index !in history.indices) return
        history[index] = ToneSyllableProgress(now,history[index].successful || correct)
        saveStudyValue(toneHistoryKey(card),history.joinToString(";") { "${it.lastSeen}:${if(it.successful) 1 else 0}" })
    }
    if (level in 1..2) saveStudyValue(toneLevelKey(card),nextToneGridLevel(level,correct).toString())
}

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

internal fun HanziDatabase.failedWritingCharacter(card: HanziCard): String? =
    studyValue("failed-writing:" + rotationAnchorKey(card))

internal fun HanziDatabase.recordFailedWritingCharacter(card: HanziCard, hanzi: String?) {
    saveStudyValue("failed-writing:" + rotationAnchorKey(card), hanzi)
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
