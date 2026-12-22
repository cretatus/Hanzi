package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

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
