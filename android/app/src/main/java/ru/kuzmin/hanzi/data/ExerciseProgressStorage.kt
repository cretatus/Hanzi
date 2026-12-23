package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Events are counted once per card and use the phone's local calendar day. */
internal fun HanziDatabase.getDailyWordProgress(now: Long): DailyWordProgress {
    val start = StatisticsPeriods(now).start(1)
    val first = mutableSetOf<Long>()
    val repeated = mutableSetOf<Long>()
    val expired = mutableSetOf<Long>()
    readableDatabase.rawQuery("""SELECT card_id, kind FROM (
        SELECT card_id, 0 AS kind FROM learning_events
            WHERE event_type='LEARNED_WORD' AND happened_at BETWEEN $start AND $now
        UNION SELECT card_id, 1 FROM card_timer_history
            WHERE was_learned=1 AND started_at BETWEEN $start AND $now
        UNION SELECT card_id, 1 FROM successful_review_events WHERE happened_at BETWEEN $start AND $now
        UNION SELECT card_id, 2 FROM card_timer_history WHERE due_at>0 AND due_at BETWEEN $start AND $now
            AND (cancelled_at=0 OR cancelled_at>=due_at)
    )""", null).use { cursor ->
        while (cursor.moveToNext()) when (cursor.getInt(1)) {
            0 -> first.add(cursor.getLong(0))
            1 -> repeated.add(cursor.getLong(0))
            2 -> expired.add(cursor.getLong(0))
        }
    }
    return DailyWordProgress(first, repeated, expired)
}

/** Existing first-learning milestones distinguish review from a first completion. */
internal fun HanziDatabase.getPreviouslyLearnedCardIds(ids: Collection<Long>): Set<Long> =
    ids.distinct().chunked(800).flatMapTo(mutableSetOf()) { chunk ->
        if (chunk.isEmpty()) return@flatMapTo emptyList()
        readableDatabase.rawQuery("""SELECT card_id FROM learning_events
            WHERE event_type='LEARNED_WORD' AND card_id IN (${chunk.joinToString(",") { "?" }})""",
            chunk.map(Long::toString).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

internal fun HanziDatabase.getDailyCorrectGoal(): Int = readableDatabase.rawQuery(
    "SELECT value FROM application_settings WHERE key='daily_correct_goal'",null).use {
    if(it.moveToFirst()) (it.getString(0).toIntOrNull() ?: 200).coerceIn(0,9999) else 200
}

internal fun HanziDatabase.getTodayCorrectAnswers(now: Long): Int = readableDatabase.rawQuery(
    "SELECT COUNT(*) FROM training_attempts WHERE is_correct=1 AND answered_at>=? AND answered_at<=?",
    arrayOf(StatisticsPeriods(now).start(1).toString(),now.toString())).use { it.moveToFirst();it.getInt(0) }

internal fun HanziDatabase.getHeaderWordCounts(setId: Long, now: Long): HeaderWordCounts = readableDatabase.rawQuery("""
    SELECT SUM(CASE WHEN s.status='REVIEW_WAITING' AND s.next_review_at>? THEN 1 ELSE 0 END),
      SUM(CASE WHEN s.status='LEARNING' OR s.status='REVIEW_WAITING' AND s.next_review_at<=? THEN 1 ELSE 0 END),
      SUM(CASE WHEN s.status='NEW' OR s.status IS NULL THEN 1 ELSE 0 END),COUNT(*)
    FROM card_set_entries e LEFT JOIN card_scheduler s ON s.card_id=e.card_id WHERE e.set_id=?
""".trimIndent(),arrayOf(now.toString(),now.toString(),setId.toString())).use {
    it.moveToFirst();HeaderWordCounts(it.getInt(0),it.getInt(1),it.getInt(2),it.getInt(3))
}
