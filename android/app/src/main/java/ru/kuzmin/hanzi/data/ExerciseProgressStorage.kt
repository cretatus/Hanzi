package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Includes early timer cancellations recorded by versions before review-loss markers. */
internal fun HanziDatabase.reviewLossCardIds(start: Long, now: Long): Set<Long> =
    readableDatabase.rawQuery("""SELECT card_id FROM card_timer_history
        WHERE due_at>0 AND due_at BETWEEN $start AND $now AND (cancelled_at=0 OR cancelled_at>=due_at)
        UNION SELECT t.card_id FROM card_timer_history t
        WHERE t.cancelled_at>0 AND t.cancelled_at BETWEEN $start AND $now AND t.due_at>t.cancelled_at
          AND EXISTS (SELECT 1 FROM training_answers a WHERE a.card_id=t.card_id AND a.is_correct=0
              AND a.answered_at BETWEEN t.cancelled_at-5000 AND MIN(t.cancelled_at+5000,$now))
          AND NOT EXISTS (SELECT 1 FROM card_timer_history replacement WHERE replacement.card_id=t.card_id
              AND replacement.due_at>replacement.started_at AND replacement.started_at=t.cancelled_at
              AND (replacement.due_at<>t.due_at OR replacement.started_at<>t.started_at))""", null).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }

/** Events are counted once per card and use the phone's local calendar day. */
internal fun HanziDatabase.getDailyWordProgress(now: Long): DailyWordProgress =
    readWordProgress(StatisticsPeriods(now).start(1),now)

/** Timers still running today; IDs allow overlap with today's actual returns to be counted once. */
internal fun HanziDatabase.getTodayPendingReviewIds(now: Long): Set<Long> {
    val end = StatisticsPeriods(now).tomorrowStart
    return readableDatabase.rawQuery("""SELECT card_id FROM card_scheduler
        WHERE status='REVIEW_WAITING' AND next_review_at>? AND next_review_at<?""",
        arrayOf(now.toString(), end.toString())).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }
}

/** Early cancellations without a replacement timer represent a return to learning. */
internal fun HanziDatabase.getTodayEarlyReviewReturnIds(now: Long): Set<Long> {
    val start = StatisticsPeriods(now).start(1)
    return readableDatabase.rawQuery("""SELECT DISTINCT t.card_id FROM card_timer_history t
        WHERE t.cancelled_at BETWEEN ? AND ? AND t.cancelled_at>0 AND t.due_at>t.cancelled_at
          AND NOT EXISTS (SELECT 1 FROM card_timer_history replacement WHERE replacement.card_id=t.card_id
            AND replacement.due_at>replacement.started_at AND replacement.started_at=t.cancelled_at
            AND (replacement.due_at<>t.due_at OR replacement.started_at<>t.started_at))""",
        arrayOf(start.toString(), now.toString())).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }
}

/** Separate timer expirations from the synthetic markers used for early errors. */
internal fun HanziDatabase.getTodayScheduledExpiryIds(now: Long): Set<Long> {
    val start = StatisticsPeriods(now).start(1)
    return readableDatabase.rawQuery("""SELECT DISTINCT card_id FROM card_timer_history
        WHERE started_at>0 AND due_at BETWEEN ? AND ? AND (cancelled_at=0 OR cancelled_at>=due_at)""",
        arrayOf(start.toString(), now.toString())).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }
}

internal fun HanziDatabase.getTodayEarlyErrorReturnIds(now: Long): Set<Long> {
    val start = StatisticsPeriods(now).start(1)
    return readableDatabase.rawQuery("""SELECT DISTINCT t.card_id FROM card_timer_history t
        WHERE t.cancelled_at BETWEEN ? AND ? AND t.cancelled_at>0 AND t.due_at>t.cancelled_at
          AND EXISTS (SELECT 1 FROM training_answers a WHERE a.card_id=t.card_id AND a.is_correct=0
              AND a.answered_at BETWEEN t.cancelled_at-5000 AND t.cancelled_at+5000)
          AND NOT EXISTS (SELECT 1 FROM card_timer_history r WHERE r.card_id=t.card_id
              AND r.due_at>r.started_at AND r.started_at=t.cancelled_at
              AND (r.due_at<>t.due_at OR r.started_at<>t.started_at))
        UNION SELECT DISTINCT t.card_id FROM card_timer_history t
        WHERE t.started_at=0 AND t.due_at BETWEEN ? AND ?
          AND EXISTS (SELECT 1 FROM training_answers a WHERE a.card_id=t.card_id AND a.is_correct=0
              AND a.answered_at BETWEEN t.due_at-5000 AND t.due_at+5000)""",
        arrayOf(start.toString(), now.toString(), start.toString(), now.toString())).use { cursor ->
        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }
}

/** Shared timer history for the dashboard and the exercise series header. */
internal fun HanziDatabase.readWordProgress(start: Long, now: Long): DailyWordProgress {
    val first = mutableSetOf<Long>()
    val repeated = mutableSetOf<Long>()
    readableDatabase.rawQuery("""SELECT card_id, kind FROM (
        SELECT card_id, 0 AS kind FROM learning_events
            WHERE event_type='LEARNED_WORD' AND happened_at BETWEEN $start AND $now
        UNION SELECT card_id, 1 FROM card_timer_history
            WHERE was_learned=1 AND started_at BETWEEN $start AND $now
        UNION SELECT card_id, 1 FROM successful_review_events WHERE happened_at BETWEEN $start AND $now
    )""", null).use { cursor ->
        while (cursor.moveToNext()) when (cursor.getInt(1)) {
            0 -> first.add(cursor.getLong(0))
            1 -> repeated.add(cursor.getLong(0))
        }
    }
    return DailyWordProgress(first, repeated, reviewLossCardIds(start, now))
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

internal fun HanziDatabase.getTodayCorrectAnswers(now: Long): Int =
    readAnswerCounts(listOf(StatisticsPeriods(now).start(1)),now).single().correct

internal fun HanziDatabase.getHeaderWordCounts(setId: Long, now: Long): HeaderWordCounts = readableDatabase.rawQuery("""
    SELECT SUM(CASE WHEN s.status='MASTERED' OR s.status='REVIEW_WAITING' AND s.next_review_at>? THEN 1 ELSE 0 END),
      SUM(CASE WHEN s.status='LEARNING' OR s.status='REVIEW_WAITING' AND s.next_review_at<=? THEN 1 ELSE 0 END),
      SUM(CASE WHEN s.status='NEW' OR s.status IS NULL THEN 1 ELSE 0 END),COUNT(*)
    FROM card_set_entries e LEFT JOIN card_scheduler s ON s.card_id=e.card_id WHERE e.set_id=?
""".trimIndent(),arrayOf(now.toString(),now.toString(),setId.toString())).use {
    it.moveToFirst();HeaderWordCounts(it.getInt(0),it.getInt(1),it.getInt(2),it.getInt(3))
}
