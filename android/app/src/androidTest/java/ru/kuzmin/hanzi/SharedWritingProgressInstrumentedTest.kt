package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.firstLearningWritingQueue
import ru.kuzmin.hanzi.data.advanceFirstLearningWriting
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.training.MutableTrainingClock

class SharedWritingProgressInstrumentedTest {
    @Test fun firstLearningQueuesWritingOnceAndKeepsPositionInBackup() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "first-writing-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        val db = HanziDatabase(context, MutableTrainingClock(100))
        try {
            val set = db.createSet("First writing fixture", "")
            val id = db.addCard(set, "木头", "mùtou", "древесина", "")
            val learning = ScheduledCard(id, CardStatus.LEARNING, cycleCorrect=4, totalPresentations=4)
            val learned = learning.copy(status=CardStatus.REVIEW_WAITING, nextReviewAt=2000,
                successfulReviewCycles=1, totalPresentations=5)
            db.saveScheduledCards(listOf(learning))
            assertTrue(db.firstLearningWritingQueue().isEmpty())
            db.saveScheduledCards(listOf(learned))
            val entry = db.firstLearningWritingQueue().single()
            assertEquals("木头", entry.hanzi)
            db.advanceFirstLearningWriting(entry, 2)
            val backup = db.exportProgressSnapshot()
            assertEquals(1, db.firstLearningWritingQueue().single().completed)
            db.importProgressSnapshot(backup)
            val remaining = db.firstLearningWritingQueue().single()
            assertEquals(1, remaining.completed)
            db.advanceFirstLearningWriting(remaining, 2)
            assertTrue(db.firstLearningWritingQueue().isEmpty())
            val restoredId = db.findCardsByHanzi("木头").first { it.pinyin == entry.pinyin }.id
            db.saveScheduledCards(listOf(learning.copy(cardId=restoredId, successfulReviewCycles=1, totalPresentations=6)))
            db.saveScheduledCards(listOf(learned.copy(cardId=restoredId, successfulReviewCycles=2, totalPresentations=7)))
            assertTrue(db.firstLearningWritingQueue().isEmpty())
        } finally { db.close(); directory.deleteRecursively() }
    }
    @Test fun migrationSharedUpdatesAndLegacyBackupKeepTheBestCharacterProgress() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "shared-writing-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        val clock = MutableTrainingClock(100)
        var db = HanziDatabase(context, clock)
        try {
            val set = db.createSet("Shared writing fixture", "")
            val first = db.addCard(set, "木", "mù", "дерево", "")
            val second = db.addCard(set, "木头", "mùtou", "древесина", "")
            db.writableDatabase.execSQL("DROP TABLE writing_progress")
            db.writableDatabase.execSQL("CREATE TABLE writing_progress(card_id INTEGER NOT NULL, hanzi TEXT NOT NULL, required_tail_strokes INTEGER NOT NULL, PRIMARY KEY(card_id,hanzi))")
            db.writableDatabase.execSQL("INSERT INTO writing_progress VALUES(?,?,?)", arrayOf(first, "木", 1))
            db.writableDatabase.execSQL("INSERT INTO writing_progress VALUES(?,?,?)", arrayOf(second, "木", 4))
            db.writableDatabase.version = 46
            db.close()
            db = HanziDatabase(context, clock)
            assertEquals(58, db.readableDatabase.version)
            assertEquals(4, db.getWritingProgress("木").requiredTailStrokes)
            assertEquals(db.getWritingProgress(first, "木"), db.getWritingProgress(second, "木"))
            db.recordWritingResult(first, "木", 4, false)
            assertEquals(3, db.getWritingProgress(second, "木").requiredTailStrokes)
            assertEquals(100L, db.getWritingProgress("木").lastPracticedAt)
            clock.advanceBy(1)
            db.recordWritingResult(second, "木", 4, true)
            val snapshot = db.exportProgressSnapshot()
            assertEquals(28, JSONObject(snapshot).getInt("version"))
            db.recordWritingResult("木", 4, false)
            db.importProgressSnapshot(snapshot)
            assertEquals(4, db.getWritingProgress("木").requiredTailStrokes)
            assertEquals(101L, db.getWritingProgress("木").lastPracticedAt)
            val legacy = JSONObject(snapshot).put("version", 17)
            legacy.getJSONObject("tables").put("writing_progress", JSONArray()
                .put(JSONObject().put("card_id", first).put("hanzi", "木").put("required_tail_strokes", 2))
                .put(JSONObject().put("card_id", second).put("hanzi", "木").put("required_tail_strokes", 4)))
            db.importProgressSnapshot(legacy.toString())
            assertEquals(4, db.getWritingProgress("木").requiredTailStrokes)
            assertEquals(0L, db.getWritingProgress("木").lastPracticedAt)
            db.deleteSet(set)
            assertEquals(4, db.getWritingProgress("木").requiredTailStrokes)
        } finally { db.close(); directory.deleteRecursively() }
    }
}
