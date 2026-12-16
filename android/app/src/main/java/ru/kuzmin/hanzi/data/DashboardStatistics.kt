package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.StatisticsPeriods

internal fun HanziDatabase.calculateDashboardStats(now: Long): DashboardStats {
    val sql = readableDatabase
    val days = StatisticsPeriods(now)
    val today = days.start(1)
    val month = days.start(30)
    val answers = sql.rawQuery("""SELECT COUNT(*),
        COALESCE(SUM(CASE WHEN answered_at >= $month THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN answered_at >= $today THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN answered_at >= $today AND is_correct=1 THEN 1 ELSE 0 END),0)
        FROM training_attempts WHERE answered_at <= $now""", null).use {
        it.moveToFirst(); List(4) { index -> it.getInt(index) }
    }
    fun milestones(type: String): List<Int> = sql.rawQuery("""SELECT COUNT(DISTINCT card_id),
        COUNT(DISTINCT CASE WHEN happened_at >= $month THEN card_id END),
        COUNT(DISTINCT CASE WHEN happened_at >= $today THEN card_id END)
        FROM learning_events WHERE event_type=? AND happened_at <= $now""", arrayOf(type)).use {
        it.moveToFirst(); List(3) { index -> it.getInt(index) }
    }
    val introduced = milestones("NEW_WORD")
    val learned = milestones("LEARNED_WORD")
    val timersStarted = sql.rawQuery("""SELECT COUNT(DISTINCT card_id) FROM (
        SELECT card_id FROM card_timer_history WHERE was_learned=1 AND started_at BETWEEN $today AND $now
        UNION SELECT card_id FROM learning_events WHERE event_type='LEARNED_WORD' AND happened_at BETWEEN $today AND $now
        UNION SELECT card_id FROM successful_review_events WHERE happened_at BETWEEN $today AND $now)""",null).use { it.moveToFirst();it.getInt(0) }
    val timersExpired = sql.rawQuery("""SELECT COUNT(DISTINCT card_id) FROM card_timer_history
        WHERE due_at>0 AND due_at BETWEEN $today AND $now AND (cancelled_at=0 OR cancelled_at>=due_at)""",null)
        .use { it.moveToFirst();it.getInt(0) }
    val activeDays = sql.rawQuery("SELECT answered_at FROM training_attempts WHERE answered_at >= CAST(? AS INTEGER) AND answered_at <= $now",
        arrayOf(month.toString())).use { cursor -> buildSet { while (cursor.moveToNext()) add(days.date(cursor.getLong(0))) }.size }
    val states = sql.rawQuery("""SELECT
        COALESCE(SUM(CASE WHEN status='MASTERED' OR status='REVIEW_WAITING' AND next_review_at > $now THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN status='LEARNING' THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN status='REVIEW_WAITING' AND next_review_at <= $now THEN 1 ELSE 0 END),0)
        FROM card_scheduler""", null).use { it.moveToFirst(); List(3) { index -> it.getInt(index) } }
    fun totalWords(condition: String, event: String): Int = sql.rawQuery("""SELECT COUNT(*) FROM (
        SELECT card_id FROM card_scheduler WHERE $condition
        UNION SELECT card_id FROM learning_events WHERE event_type=?)""", arrayOf(event)).use { it.moveToFirst(); it.getInt(0) }
    return DashboardStats(
        LearningMetrics(answers[0], totalWords("status!='NEW' OR total_presentations>0", "NEW_WORD"),
            totalWords("successful_review_cycles>0", "LEARNED_WORD")),
        LearningMetrics(answers[1], introduced[1], learned[1]), 30,
        LearningMetrics(answers[2], introduced[2], learned[2]), answers[3], activeDays, states[0], states[1], states[2],timersStarted,timersExpired)
}
