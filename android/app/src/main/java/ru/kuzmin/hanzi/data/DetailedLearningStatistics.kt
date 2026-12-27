package ru.kuzmin.hanzi.data

internal fun HanziDatabase.calculateDetailedLearningStats(languageCode: String, now: Long): DetailedLearningStats {
    val db = readableDatabase
    val periods = ru.kuzmin.hanzi.training.StatisticsPeriods(now)
    val todayStart = periods.start(1)
    fun scalar(query: String, args: Array<String> = emptyArray()): Int = db.rawQuery(query, args).use { cursor ->
        if (cursor.moveToFirst()) cursor.getInt(0) else 0
    }
    val firstActivity = db.rawQuery("SELECT MIN(value) FROM (SELECT MIN(answered_at) AS value FROM training_attempts UNION ALL SELECT MIN(happened_at) AS value FROM learning_events)", null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }
    val daysSinceStart = firstActivity?.let(periods::daysSince) ?: 1
    val weekDays = 7
    val monthDays = 30
    val starts = listOf(todayStart,periods.start(weekDays),periods.start(monthDays),firstActivity?.let(periods::dayStart) ?: todayStart)
    val answerCounts = readAnswerCounts(starts,now)
    fun period(start: Long, days: Int, answers: AnswerCounts): PeriodLearningStats {
        val args = arrayOf(start.toString())
        val newCards = scalar("SELECT COUNT(DISTINCT card_id) FROM learning_events WHERE event_type = 'NEW_WORD' AND happened_at >= ?", args)
        val learned = scalar("SELECT COUNT(DISTINCT card_id) FROM learning_events WHERE event_type = 'LEARNED_WORD' AND happened_at >= ?", args)
        val learnedFromNew = scalar("""
            SELECT COUNT(DISTINCT n.card_id) FROM learning_events n
            JOIN learning_events l ON l.card_id = n.card_id AND l.event_type = 'LEARNED_WORD' AND l.happened_at >= ?
            WHERE n.event_type = 'NEW_WORD' AND n.happened_at >= ?
        """.trimIndent(), arrayOf(start.toString(), start.toString()))
        val reviews = scalar("SELECT COUNT(*) FROM successful_review_events WHERE happened_at >= ?", args)
        return PeriodLearningStats(days, answers.total, answers.correct, answers.errors, newCards, learned, learnedFromNew, reviews)
    }
    val (today,week,month,allTime) = starts.mapIndexed { index,start ->
        period(start,listOf(1,weekDays,monthDays,daysSinceStart)[index],answerCounts[index])
    }
    val dictionaryStats = getSets().map { set ->
        val setArgs = arrayOf(set.id.toString())
        val exercises = scalar("SELECT COUNT(*) FROM dictionary_attempts WHERE set_id = ?", setArgs)
        val correct = scalar("SELECT COUNT(*) FROM dictionary_attempts WHERE set_id = ? AND is_correct = 1", setArgs)
        val newCards = scalar("""
            SELECT COUNT(DISTINCT e.card_id) FROM card_set_entries e JOIN learning_events l ON l.card_id = e.card_id
            WHERE e.set_id = ? AND l.event_type = 'NEW_WORD'
        """.trimIndent(), setArgs)
        val learned = scalar("""
            SELECT COUNT(DISTINCT e.card_id) FROM card_set_entries e JOIN learning_events l ON l.card_id = e.card_id
            WHERE e.set_id = ? AND l.event_type = 'LEARNED_WORD'
        """.trimIndent(), setArgs)
        val reviews = scalar("SELECT COUNT(*) FROM successful_review_events WHERE set_id = ?", setArgs)
        val newQueue = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'NEW'", setArgs)
        val learning = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'LEARNING'", setArgs)
        val waiting = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'REVIEW_WAITING' AND s.next_review_at > $now", setArgs)
        val due = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'REVIEW_WAITING' AND s.next_review_at <= $now", setArgs)
        val mastered = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'MASTERED'", setArgs)
        DictionaryLearningStats(set.name, exercises, correct, exercises - correct, newCards, learned, reviews, newQueue, learning, waiting, due, mastered)
    }
    val exerciseStats = db.rawQuery("""
        SELECT exercise_type, SUM(is_correct), SUM(CASE WHEN is_correct = 0 THEN 1 ELSE 0 END)
        FROM training_attempts GROUP BY exercise_type ORDER BY COUNT(*) DESC, exercise_type
    """.trimIndent(), null).use { cursor ->
        buildList { while (cursor.moveToNext()) add(ExerciseAnswerStats(cursor.getString(0), cursor.getInt(1), cursor.getInt(2))) }
    }
    val difficultCards = db.rawQuery("""
        SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(t.translation, ''), c.translation), c.note, c.part_of_speech, c.is_system,
               SUM(CASE WHEN a.is_correct = 0 THEN 1 ELSE 0 END) AS errors, COUNT(*) AS attempts
        FROM training_answers a JOIN cards c ON c.id = a.card_id
        LEFT JOIN card_translations t ON t.card_id = c.id AND t.language_code = ?
        WHERE a.answered_at >= ? AND a.is_correct = 0
        GROUP BY c.id ORDER BY errors DESC, attempts DESC, c.hanzi LIMIT 5
    """.trimIndent(), arrayOf(languageCode, periods.start(month.dayCount).toString())).use { cursor ->
        buildList { while (cursor.moveToNext()) add(DifficultyCard(
            HanziCard(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4), cursor.getString(5), isSystem = cursor.getInt(6) != 0),
            cursor.getInt(7), cursor.getInt(8),
        )) }
    }
    val progress = getDailyWordProgress(now)
    val early = getTodayEarlyReviewReturnIds(now)
    val errors = getTodayEarlyErrorReturnIds(now)
    val expired = getTodayScheduledExpiryIds(now)
    val pending = getTodayPendingReviewIds(now)
    val tomorrow = scalar("""SELECT COUNT(*) FROM card_scheduler WHERE status='REVIEW_WAITING'
        AND next_review_at>=? AND next_review_at<?""",
        arrayOf(periods.tomorrowStart.toString(), periods.dayAfterTomorrowStart.toString()))
    val review = DailyReviewDetails(
        learned = progress.completedCount,
        total = (progress.expired + early + pending).size,
        expired = expired.size, pending = pending.size, scheduledTotal = (expired + pending).size,
        earlyErrors = errors.size, earlyOther = (early - errors).size, tomorrow = tomorrow,
    )
    return DetailedLearningStats(today, week, month, allTime, dictionaryStats, exerciseStats, difficultCards, review)
}
