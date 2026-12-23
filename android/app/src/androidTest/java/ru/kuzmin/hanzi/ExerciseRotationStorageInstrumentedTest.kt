package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ExerciseRotationStorageInstrumentedTest {
    @Test fun historyCountsSharedAttemptsOnceAndKeepsOnlyAnchorAsIndependent() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "rotation-${System.nanoTime()}").apply { mkdirs() }
        val clock = MutableTrainingClock(1_000_000L)
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(dir, name)
        }, clock)
        try {
            val set = db.createSet("Rotation history", "")
            val first = db.addCard(set, "龘", "da", "один", "")
            val second = db.addCard(set, "靐", "bing", "два", "")
            db.recordAnswer(first, false, exerciseType = ExerciseType.HANZI_TO_TONES.name)
            val key = "context-test-anchor-" + rotationAnchorKey(db.getCardsByIds(listOf(first)).single())
            db.recordAnswer(first, true, exerciseType = ExerciseType.SENTENCE_ORDER.name, attemptKey = key)
            db.recordAnswer(second, true, exerciseType = ExerciseType.SENTENCE_ORDER.name, attemptKey = key)
            val a = db.rotationHistory(first)
            val b = db.rotationHistory(second)
            assertEquals(2L, a.currentOrdinal)
            assertEquals(2L, b.currentOrdinal)
            assertTrue(a.answers.last().independent)
            assertFalse(b.answers.last().independent)
            assertEquals(a.answers.last().ordinal, b.answers.last().ordinal)
            val backup = db.exportProgressSnapshot()
            db.importProgressSnapshot(backup)
            val restored = db.getCards(db.getSets().single { it.name == "Rotation history" }.id)
                .single { it.hanzi == "龘" }
            val restoredHistory = db.rotationHistory(restored.id)
            assertEquals(2, restoredHistory.answers.size)
            assertTrue(restoredHistory.answers.last().independent)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }
}
