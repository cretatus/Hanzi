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
            assertEquals(52, db.readableDatabase.version)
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
            val snapshot = db.exportProgressSnapshot()
            assertTrue(snapshot.length < 200_000)
            assertEquals(23, JSONObject(snapshot).getInt("version"))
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
