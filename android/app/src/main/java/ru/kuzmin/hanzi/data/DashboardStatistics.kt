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
    fun startedSince(start: Long) = sql.rawQuery("""SELECT COUNT(DISTINCT card_id) FROM (
        SELECT card_id FROM card_timer_history WHERE was_learned=1 AND started_at BETWEEN $start AND $now
        UNION SELECT card_id FROM learning_events WHERE event_type='LEARNED_WORD' AND happened_at BETWEEN $start AND $now
        UNION SELECT card_id FROM successful_review_events WHERE happened_at BETWEEN $start AND $now)""", null)
        .use { it.moveToFirst(); it.getInt(0) }
    fun expiredSince(start: Long) = sql.rawQuery("""SELECT COUNT(DISTINCT card_id) FROM card_timer_history
        WHERE due_at>0 AND due_at BETWEEN $start AND $now AND (cancelled_at=0 OR cancelled_at>=due_at)""", null).use { it.moveToFirst(); it.getInt(0) }
    val timersStarted = startedSince(today)
    val timersExpired = expiredSince(today)
    val tomorrow = days.today.plusDays(1).atStartOfDay(days.zone).toInstant().toEpochMilli()
    val timersRemaining = sql.rawQuery("""SELECT COUNT(*) FROM card_scheduler
        WHERE status='REVIEW_WAITING' AND next_review_at>$now AND next_review_at<$tomorrow""", null)
        .use { it.moveToFirst(); it.getInt(0) }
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
    val newLearned = sql.rawQuery("""SELECT COUNT(DISTINCT e.card_id) FROM learning_events e
        JOIN card_scheduler s ON s.card_id=e.card_id
        WHERE e.event_type='LEARNED_WORD' AND e.happened_at BETWEEN $month AND $now
        AND (s.status='MASTERED' OR s.status='REVIEW_WAITING' AND s.next_review_at>$now)""", null)
        .use { it.moveToFirst(); it.getInt(0) }
    data class HskProgress(val level: Int,val total: Int,val current: Int,val ever: Int)
    val levels = sql.rawQuery("""SELECT s.name, COUNT(DISTINCT e.card_id),
        COUNT(DISTINCT CASE WHEN sc.status='MASTERED' OR sc.status='REVIEW_WAITING' AND sc.next_review_at>$now THEN e.card_id END),
        COUNT(DISTINCT CASE WHEN l.card_id IS NOT NULL OR COALESCE(sc.successful_review_cycles,0)>0
            OR sc.status IN ('MASTERED','REVIEW_WAITING') THEN e.card_id END)
        FROM card_sets s JOIN card_set_entries e ON e.set_id=s.id
        JOIN study_order o ON o.set_id=s.id AND o.enabled=1
        LEFT JOIN learning_events l ON l.card_id=e.card_id AND l.event_type='LEARNED_WORD' AND l.happened_at<=$now
        LEFT JOIN card_scheduler sc ON sc.card_id=e.card_id
        WHERE s.is_read_only=1 AND s.name IN ('HSK-1','HSK-2','HSK-3','HSK-4','HSK-5','HSK-6')
        GROUP BY s.name ORDER BY s.name""", null).use { c -> buildList {
            while (c.moveToNext()) add(HskProgress(c.getString(0).substringAfter('-').toInt(),c.getInt(1),c.getInt(2),c.getInt(3)))
        } }
    val unfinished=levels.firstOrNull { !(it.current*5L>it.total*4L && it.ever==it.total) }
    val hskLevel=unfinished?.level ?: if(levels.isEmpty()) -1 else 0
    val hskTotal=unfinished?.total ?: 0
    val hskLearned=unfinished?.current ?: 0
    val available = sql.rawQuery("SELECT content FROM dictionary_phrases", null).use { c -> buildSet {
        while (c.moveToNext()) add(phraseContentKey(c.getString(0)))
    } }
    val completed = sql.rawQuery("""SELECT p.content FROM phrase_order_progress o
        JOIN dictionary_phrases p ON p.id=o.phrase_id
        WHERE o.full_assembly_last_success_at BETWEEN $month AND $now""", null).use { c -> buildSet {
            while (c.moveToNext()) add(phraseContentKey(c.getString(0)))
        } }.intersect(available).size
    return DashboardStats(
        LearningMetrics(answers[0], totalWords("status!='NEW' OR total_presentations>0", "NEW_WORD"),
            totalWords("successful_review_cycles>0", "LEARNED_WORD")),
        LearningMetrics(answers[1], introduced[1], learned[1]), 30,
        LearningMetrics(answers[2], introduced[2], learned[2]), answers[3], activeDays, states[0], states[1], states[2],
        timersStarted, timersExpired, startedSince(month), expiredSince(month), newLearned, completed, available.size,
        hskLevel, hskLearned, hskTotal, todayTimersRemaining=timersRemaining)
}
