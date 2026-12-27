package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.util.TimeZone
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class DashboardStatisticsInstrumentedTest {
    @Test fun todayReviewCountsExpiredAndRemainingTimersWithinLocalCalendarDay() {
        val previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "dashboard-review-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        // A 25-hour calendar day: the end must be local midnight, not start + 24 hours.
        val clock = MutableTrainingClock(Instant.parse("2026-10-25T10:00:00Z").toEpochMilli())
        val db = HanziDatabase(context, clock)
        try {
            val now = clock.nowMillis()
            val days = StatisticsPeriods(now)
            val start = days.start(1)
            val end = days.today.plusDays(1).atStartOfDay(days.zone).toInstant().toEpochMilli()
            assertEquals(25*60*60*1000L,end-start)
            val set = db.createSet("Today's review timers", "")
            val cards = (0..9).map { db.addCard(set,(0x9F80+it).toChar().toString().repeat(2),"review$it","word$it","") }
            val sql = db.writableDatabase
            fun timer(index: Int, due: Long) {
                sql.execSQL("UPDATE card_scheduler SET status='REVIEW_WAITING',next_review_at=? WHERE card_id=?",arrayOf(due,cards[index]))
                sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,1)",arrayOf(cards[index],due,start-10000))
            }
            timer(0,start)
            timer(1,now)
            timer(2,start-1)
            timer(3,now+1)
            timer(4,end-1)
            timer(5,end)
            timer(6,end+1000)
            timer(7,now-1000)
            sql.execSQL("UPDATE card_timer_history SET cancelled_at=due_at-1 WHERE card_id=?",arrayOf(cards[7]))
            sql.execSQL("UPDATE card_scheduler SET status='LEARNING',next_review_at=0 WHERE card_id=?",arrayOf(cards[7]))
            timer(8,now+5000)
            sql.execSQL("UPDATE card_timer_history SET cancelled_at=? WHERE card_id=?",arrayOf(now,cards[8]))
            sql.execSQL("UPDATE card_scheduler SET status='LEARNING',next_review_at=0 WHERE card_id=?",arrayOf(cards[8]))
            db.recordAnswer(cards[8], false, exerciseType = "WORD_MATCH")
            timer(9,now+10000)
            // A rescheduled timer's old deadline must not inflate the forecast.
            sql.execSQL("UPDATE card_timer_history SET cancelled_at=? WHERE card_id=?",arrayOf(now,cards[9]))
            sql.execSQL("UPDATE card_scheduler SET next_review_at=? WHERE card_id=?",arrayOf(end+2000,cards[9]))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,0)",
                arrayOf(cards[9],end+2000,now))
            db.linkExistingCard(db.createSet("Shared membership", ""),cards[4])
            fun check(expired: Int, remaining: Int) {
                val stats = db.getDashboardStats()
                assertEquals(expired,stats.todayTimersExpired)
                assertEquals(remaining,stats.todayTimersRemaining)
            }
            check(3,2)
            val detail = db.getDetailedLearningStats().dailyReview
            assertEquals(6, detail.total)
            assertEquals(2, detail.expired)
            assertEquals(2, detail.pending)
            assertEquals(4, detail.scheduledTotal)
            assertEquals(1, detail.earlyErrors)
            assertEquals(1, detail.earlyOther)
            assertEquals(3, detail.tomorrow)
            clock.advanceBy(1)
            check(4,1)
            clock.advanceBy(end-1-clock.nowMillis())
            check(5,0)
            clock.advanceBy(1)
            check(1,2) // At midnight the expired count starts anew.
        } finally { db.close(); directory.deleteRecursively(); TimeZone.setDefault(previousZone) }
    }

    @Test fun hskSummaryUsesCurrentTimersStrictThresholdAndEnabledLevels() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "dashboard-hsk-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val clock = MutableTrainingClock(Instant.parse("2026-12-19T12:00:00Z").toEpochMilli())
        val db = HanziDatabase(context, clock)
        try {
            val sql = db.writableDatabase
            val order = db.getStudyOrder()
            val sets = (1..3).map { level -> order.single { it.name == "HSK-$level" } }
            val ids = sets.map { set ->
                db.getSetCardIds(set.setId).take(10).also { cards ->
                    assertEquals(10, cards.size)
                    sql.execSQL("DELETE FROM card_set_entries WHERE set_id=? AND card_id NOT IN (${cards.joinToString(",")})", arrayOf(set.setId))
                    sql.execSQL("UPDATE card_scheduler SET status='NEW',next_review_at=0,successful_review_cycles=0 WHERE card_id IN (${cards.joinToString(",")})")
                }
            }
            // Deliberately reverse study order: the summary must still choose the lowest HSK number.
            db.saveStudyOrder(sets.reversed() + order.filter { it.setId !in sets.map { s -> s.setId } }.map { it.copy(enabled=false) })
            fun green(card: Long, until: Long = clock.nowMillis()+86_400_000) {
                sql.execSQL("UPDATE card_scheduler SET status='REVIEW_WAITING',next_review_at=? WHERE card_id=?", arrayOf(until,card))
            }
            fun previouslyLearned(card: Long) {
                sql.execSQL("UPDATE card_scheduler SET status='LEARNING',next_review_at=0 WHERE card_id=?", arrayOf(card))
                sql.execSQL("INSERT OR IGNORE INTO learning_events(card_id,event_type,happened_at) VALUES(?,'LEARNED_WORD',?)", arrayOf(card,clock.nowMillis()-1000))
            }
            fun check(level: Int, learned: Int, total: Int=10) {
                val stats=db.getDashboardStats()
                assertEquals(level,stats.hskLevel)
                assertEquals(learned,stats.hskLearned)
                assertEquals(total,stats.hskTotal)
            }
            ids[0].take(9).forEach { green(it) }
            previouslyLearned(ids[0][9])
            ids[1].take(8).forEach { green(it) }
            ids[1].drop(8).forEach { previouslyLearned(it) }
            ids[2].take(2).forEach { green(it) }
            check(2,8) // Exactly 80% does not graduate this summary level.
            green(ids[1][8])
            sql.execSQL("DELETE FROM learning_events WHERE card_id=?", arrayOf(ids[1][9]))
            check(2,9) // More than 80%, but one word has never been learned.
            previouslyLearned(ids[1][9])
            check(3,2) // Count current timers, not historical successes.
            sql.execSQL("UPDATE study_order SET enabled=0 WHERE set_id=?", arrayOf(sets[1].setId))
            sql.execSQL("UPDATE card_scheduler SET status='NEW',next_review_at=0 WHERE card_id IN (${ids[1].joinToString(",")})")
            check(3,2) // Disabled unfinished HSK-2 is ignored.
            ids[2].take(9).forEach { green(it) }
            previouslyLearned(ids[2][9])
            check(0,0,0) // All enabled levels meet the rule.
            green(ids[0][0],clock.nowMillis()+1000)
            clock.advanceBy(2000)
            check(1,8) // Expiry can make an earlier level unfinished again.
            sql.execSQL("UPDATE study_order SET enabled=0")
            check(-1,0,0)
        } finally { db.close(); directory.deleteRecursively() }
    }

    @Test fun dashboardUsesTransitionsAndRetainsFullAssemblyTimeAfterBackup() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "dashboard-period-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val clock = MutableTrainingClock(Instant.parse("2026-12-05T12:00:00Z").toEpochMilli())
        val db = HanziDatabase(context, clock)
        try {
            val now = clock.nowMillis()
            val set = db.createSet("Dashboard transitions", "")
            val cards = (0..3).map { db.addCard(set, (0x9F80 + it).toChar().toString().repeat(2), "pinyin$it", "word$it", "") }
            val sql = db.writableDatabase
            cards.forEachIndexed { index, id ->
                val status = when (index) { 0, 1 -> "REVIEW_WAITING"; 2 -> "LEARNING"; else -> "REVIEW_WAITING" }
                val due = if (index == 3) now - 1000 else now + 86_400_000
                sql.execSQL("UPDATE card_scheduler SET status=?, next_review_at=? WHERE card_id=?", arrayOf(status, due, id))
            }
            sql.execSQL("INSERT INTO learning_events(card_id,event_type,happened_at) VALUES(?, 'LEARNED_WORD', ?)", arrayOf(cards[0], now - 1000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,1)", arrayOf(cards[0], now + 86_400_000, now - 1000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,1)", arrayOf(cards[1], now + 86_400_000, now - 2000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,0)", arrayOf(cards[3], now - 1000, now - 100_000))
            // A timer cancelled before expiry must never contribute to the expired count.
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned,cancelled_at) VALUES(?,?,?,0,?)", arrayOf(cards[2], now - 1000, now - 100_000, now - 2000))
            val phrase = db.savePhrase(DictionaryPhrase(setId=set, textKey="dashboard", number=1, content="你好世界", pinyin="", translation="hello", construction=""), cards)
            db.recordSentenceOrderAnswer(phrase, correct=true, fullAssembly=true)
            db.recordSentenceOrderAnswer(phrase, correct=false, fullAssembly=true)
            for (level in 1..3) sql.execSQL("""INSERT OR IGNORE INTO learning_events(card_id,event_type,happened_at)
                SELECT e.card_id,'LEARNED_WORD',? FROM card_set_entries e JOIN card_sets s ON s.id=e.set_id
                JOIN cards c ON c.id=e.card_id AND c.is_system=1 WHERE s.name=? LIMIT ?""",
                arrayOf(now - 31L * 24 * 60 * 60 * 1000, "HSK-$level", if (level == 3) 224 else 10000))
            sql.execSQL("""UPDATE card_scheduler SET status='REVIEW_WAITING',next_review_at=? WHERE card_id IN (
                SELECT card_id FROM learning_events WHERE event_type='LEARNED_WORD' AND happened_at=?)""",
                arrayOf(now+86_400_000,now-31L*24*60*60*1000))
            // Some catalog cards belong to multiple HSK levels. Fix HSK-3's current
            // count explicitly, without changing its historical learned events.
            val hsk3Ids = db.getSetCardIds(db.getStudyOrder().single { it.name=="HSK-3" }.setId).toList()
            sql.execSQL("UPDATE card_scheduler SET status='LEARNING',next_review_at=0 WHERE card_id IN (${hsk3Ids.joinToString(",")})")
            sql.execSQL("UPDATE card_scheduler SET status='REVIEW_WAITING',next_review_at=? WHERE card_id IN (${hsk3Ids.take(224).joinToString(",")})", arrayOf(now+86_400_000))
            val stats = db.getDashboardStats()
            assertEquals(2, stats.todayTimersStarted)
            assertEquals(1, stats.todayTimersExpired)
            val series = db.getDailyWordProgress(now)
            assertEquals(stats.todayTimersStarted,series.completedCount)
            assertEquals(stats.todayTimersExpired,series.lossCount)
            assertEquals(stats.todayTimersStarted-stats.todayTimersExpired,series.balance+series.newCount)
            assertEquals(2, stats.monthTimersStarted)
            assertEquals(1, stats.monthTimersExpired)
            assertEquals(1, stats.monthNewLearned)
            assertEquals(1, stats.monthPhrasesCompleted)
            assertTrue(stats.availablePhrases >= 1)
            assertEquals(3, stats.hskLevel)
            assertEquals(224, stats.hskLearned)
            val snapshot = db.exportProgressSnapshot()
            db.importProgressSnapshot(snapshot)
            val restored = db.getDashboardStats()
            assertEquals(stats.monthPhrasesCompleted, restored.monthPhrasesCompleted)
            assertEquals(stats.monthTimersStarted, restored.monthTimersStarted)
            assertEquals(stats.hskLearned, restored.hskLearned)
            val oldSnapshot = JSONObject(snapshot).put("version", 24)
            val oldOrders = oldSnapshot.getJSONObject("tables").getJSONArray("phrase_order_progress")
            for (i in 0 until oldOrders.length()) oldOrders.getJSONObject(i).remove("full_assembly_last_success_at")
            db.importProgressSnapshot(oldSnapshot.toString())
            assertEquals(0, db.getDashboardStats().monthPhrasesCompleted)
        } finally { db.close(); directory.deleteRecursively() }
    }

    @Test fun localPeriodsCountResponsesOnceAndPreserveMigrationAndBackup() {
        val previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Moscow"))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "dashboard-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val clock = MutableTrainingClock(Instant.parse("2026-12-05T20:59:59Z").toEpochMilli())
        var db = HanziDatabase(context, clock)
        try {
            val set = db.createSet("Dashboard fixture", "")
            val ids = (0..3).map { db.addCard(set, (0x9F80 + it).toChar().toString().repeat(2), "pinyin$it", "значение$it", "") }
            db.saveScheduledCards(ids.map { ScheduledCard(it, CardStatus.LEARNING, cycleCorrect = 4, cycleErrors = 1, totalPresentations = 4) })
            db.recordAnswer(ids[0], true, exerciseType = ExerciseType.HANZI_TO_TRANSLATION.name)
            val beforeUpgrade = db.getScheduledCardsByIds(ids)
            db.writableDatabase.execSQL("DROP VIEW training_attempts")
            db.writableDatabase.execSQL("DROP VIEW dictionary_attempts")
            db.writableDatabase.execSQL("DROP TABLE phrase_training_attempts")
            val key = "CASE WHEN attempt_key='' THEN 'row-' || id ELSE attempt_key END"
            db.writableDatabase.execSQL("CREATE VIEW training_attempts AS SELECT MIN(id) id, MIN(answered_at) answered_at, MIN(is_correct) is_correct, exercise_type FROM training_answers GROUP BY $key")
            db.writableDatabase.execSQL("CREATE VIEW dictionary_attempts AS SELECT MIN(id) id, set_id, MIN(answered_at) answered_at, MIN(is_correct) is_correct FROM training_answers GROUP BY set_id,$key")
            db.writableDatabase.version = 50
            db.close()
            db = HanziDatabase(context, clock)
        assertEquals(58, db.readableDatabase.version)
            assertEquals(beforeUpgrade, db.getScheduledCardsByIds(ids))
            assertEquals(1, db.getDashboardStats().today.exercises)
            clock.advanceBy(60_000)
            db.recordAnswer(ids[0], false, exerciseType = "WORD_MATCH", attemptKey = "matching")
            db.recordAnswer(ids[1], false, exerciseType = "WORD_MATCH", attemptKey = "matching")
            db.recordAnswer(ids[0], true, exerciseType = "SENTENCE_ORDER", attemptKey = "context")
            db.recordAnswer(ids[1], true, exerciseType = "SENTENCE_ORDER", attemptKey = "context")
            db.recordPhraseTrainingAttempt(set, true, "phrase-good")
            db.recordAnswer(ids[0], true, exerciseType = "SENTENCE_ORDER", attemptKey = "phrase-good")
            db.recordAnswer(ids[1], true, exerciseType = "SENTENCE_ORDER", attemptKey = "phrase-good")
            db.recordPhraseTrainingAttempt(set, false, "phrase-bad")
            db.recordAnswer(ids[0], false, exerciseType = "HANZI_TO_TRANSLATION")
            db.recordConfusedChoice(ids[1], SchedulerConfig(), clock.nowMillis())
            val a = db.getScheduledCardsByIds(listOf(ids[0])).single()
            db.saveScheduledCards(listOf(CardScheduler().answer(a, true, clock.nowMillis()))) // Graduates with an earlier error.
            val b = db.getScheduledCardsByIds(listOf(ids[1])).single()
            db.saveScheduledCards(listOf(CardScheduler().scheduleManualReview(b, 100_000, clock.nowMillis())))
            db.saveScheduledCards(listOf(ScheduledCard(ids[2], CardStatus.REVIEW_WAITING, nextReviewAt = clock.nowMillis() - 1)))
            db.linkExistingCard(db.createSet("Second membership", ""), ids[0])
            val stats = db.getDashboardStats()
            assertEquals(6, stats.total.exercises)
            assertEquals(5, stats.today.exercises)
            assertEquals(2, stats.todayCorrect)
            assertEquals(2, stats.monthActiveDays)
            assertEquals(1, stats.today.learnedWords)
            assertEquals(2, stats.currentlyLearned)
            assertEquals(1, stats.currentlyLearning)
            assertEquals(1, stats.dueForReview)
            assertEquals(5, db.getDetailedLearningStats().today.exercises)
            assertEquals(2, db.getDetailedLearningStats().today.correct)
            assertEquals(stats.todayCorrect,db.getTodayCorrectAnswers(clock.nowMillis()))
            val snapshot = db.exportProgressSnapshot()
            assertTrue(snapshot.length < 200_000)
        assertEquals(28, JSONObject(snapshot).getInt("version"))
            val states = db.getScheduledCardsByIds(ids).map { it.copy(cardId = 0) }
            db.importProgressSnapshot(snapshot)
            assertEquals(stats, db.getDashboardStats())
            val restoredSet = db.getSets().first { it.name == "Dashboard fixture" }.id
            assertEquals(states, db.getScheduledCardsByIds(db.getSetCardIds(restoredSet).toList()).map { it.copy(cardId = 0) })
            assertEquals(2, db.readableDatabase.rawQuery("SELECT COUNT(*) FROM phrase_training_attempts WHERE set_id=?", arrayOf(restoredSet.toString())).use { it.moveToFirst(); it.getInt(0) })
            val oldSnapshot = JSONObject(snapshot).put("version", 21)
            oldSnapshot.getJSONObject("tables").remove("phrase_training_attempts")
            db.importProgressSnapshot(oldSnapshot.toString())
            assertEquals(4, db.getDashboardStats().today.exercises) // Old snapshots have no standalone phrase-error event.
        } finally { db.close(); directory.deleteRecursively(); TimeZone.setDefault(previousZone) }
    }
}
