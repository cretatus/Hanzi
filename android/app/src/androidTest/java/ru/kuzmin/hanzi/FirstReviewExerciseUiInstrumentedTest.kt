package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class FirstReviewExerciseUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun expiredReviewSurvivesMatchingRestartAndBackupThenUsesItsWorstAvailableExerciseOnce() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "first-review-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val now = System.currentTimeMillis()
        var db = HanziDatabase(context, MutableTrainingClock(now))
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            var set = db.createSet("First review fixture", "")
            val words = (0 until 7).map { (0x9F90 + it).toChar().toString().repeat(2) }
            var ids = words.mapIndexed { i, word -> db.addCard(set, word,
                "test${('a'.code + i).toChar()}", "значение$i", "") }
            fun history(type: ExerciseType, correct: Int, errors: Int) {
                repeat(correct) { db.recordAnswer(ids[0], true, exerciseType = type.name) }
                repeat(errors) { db.recordAnswer(ids[0], false, exerciseType = type.name) }
            }
            history(ExerciseType.HANZI_TO_TRANSLATION, 8, 2)
            history(ExerciseType.HANZI_TO_PINYIN, 1, 3)
            history(ExerciseType.AUDIO_TO_HANZI, 0, 20) // Unavailable with sound disabled.
            history(ExerciseType.WORD_MATCH, 0, 30) // A matching type cannot be an individual question.
            db.saveScheduledCards(ids.mapIndexed { i, id -> ScheduledCard(id,
                if (i == 0) CardStatus.REVIEW_WAITING else CardStatus.LEARNING,
                cycleCorrect = if (i == 0) 0 else 4, reviewIntervalMillis = 200_000,
                nextReviewAt = if (i == 0) now - 1 else 0,
                learningOrigin = if (i == 1) LearningOrigin.REVIEW else LearningOrigin.NONE) })
            // Recreate the actual prior scheduler shape, preserving its constraints.
            val sql = db.writableDatabase
            val columns = sql.rawQuery("PRAGMA table_info(card_scheduler)", null).use { cursor ->
                buildList { while (cursor.moveToNext()) if (cursor.getString(1) != "review_first_pending") {
                    val name = cursor.getString(1)
                    val definition = "\"$name\" ${cursor.getString(2)}" +
                        (if (cursor.getInt(5) != 0) " PRIMARY KEY" else "") +
                        (if (cursor.getInt(3) != 0) " NOT NULL" else "") +
                        (if (!cursor.isNull(4)) " DEFAULT ${cursor.getString(4)}" else "")
                    add(name to definition)
                } }
            }
            val names = columns.joinToString(",") { "\"${it.first}\"" }
            sql.execSQL("CREATE TABLE old_scheduler(${columns.joinToString(",") { it.second }}, FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE)")
            sql.execSQL("INSERT INTO old_scheduler($names) SELECT $names FROM card_scheduler")
            sql.execSQL("DROP TABLE card_scheduler")
            sql.execSQL("ALTER TABLE old_scheduler RENAME TO card_scheduler")
            sql.version = 48
            db.close()
            db = HanziDatabase(context, MutableTrainingClock(now))
            assertEquals(51, db.readableDatabase.version)
            assertTrue(db.getScheduledCardsByIds(listOf(ids[1])).single().reviewFirstPending)
            val stats = db.getReviewExerciseHistory(ids).getValue(ids[0])
            assertEquals(ExerciseAnswerStats("HANZI_TO_PINYIN", 1, 3), stats.single { it.exerciseType == "HANZI_TO_PINYIN" })
            assertTrue(stats.none { it.exerciseType == "WORD_MATCH" })
            // A real standalone field is saved only after the working stack
            // has activated its due cards. Respect that restoration invariant.
            db.saveScheduledCards(listOf(CardScheduler().beginCycle(db.getScheduledCardsByIds(listOf(ids[0])).single())))
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, listOf(ids[0]), 0,
                WordMatchingBoard(ids, ids.reversed())))
            fun mount() {
                val cards = db.getCards(set)
                val states = db.getScheduledTrainingCards(7, set)
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
                    Surface(Modifier.fillMaxSize().padding(padding)) {
                        Training(cards, states, 7, set, null, null, LocalTrainingMode.WORDS,
                            false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru", db,
                            MutableTrainingClock(now), {}, {}, wordExercisesAfterMatching = false)
                    }
                } } } }
            }
            mount()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.screen").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(3, db.getScheduledCardsByIds(listOf(ids[0])).single().cycleCorrect)
            assertTrue(db.getScheduledCardsByIds(listOf(ids[0])).single().reviewFirstPending)
            ids.forEach { id ->
                rule.onNodeWithTag("matching.word.$id").performScrollTo().performClick()
                rule.onNodeWithTag("matching.translation.$id").performScrollTo().performClick()
            }
            val afterMatching = db.getScheduledCardsByIds(listOf(ids[0])).single()
            assertEquals(4, afterMatching.cycleCorrect)
            assertTrue(afterMatching.reviewFirstPending)
            assertEquals(CardStatus.REVIEW_WAITING, db.getScheduledCardsByIds(listOf(ids[1])).single().status)
            rule.onNodeWithTag("matching.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.question").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(ExerciseType.HANZI_TO_PINYIN, db.getTrainingSession()!!.exerciseType)
            clear()
            val snapshot = db.exportProgressSnapshot()
            assertEquals(22, JSONObject(snapshot).getInt("version"))
            db.saveScheduledCards(listOf(afterMatching.copy(reviewFirstPending = false)))
            db.importProgressSnapshot(snapshot)
            set = db.getSets().single { it.name == "First review fixture" }.id
            val restored = db.getCards(set).associateBy { it.hanzi }
            ids = words.map { restored.getValue(it).id }
            assertTrue(db.getScheduledCardsByIds(listOf(ids[0])).single().reviewFirstPending)
            // If a planned matching field was not built before exit, its safe
            // individual fallback must also honour the pending review priority.
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, listOf(ids[0]), 0))
            mount()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.question").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Как это читается?").assertExists()
            rule.onAllNodes(hasTestTag("training.answer.0") or hasTestTag("training.answer.1"))[0].performScrollTo().performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { !db.getScheduledCardsByIds(listOf(ids[0])).single().reviewFirstPending }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.next").fetchSemanticsNodes().isEmpty() }
            assertEquals(0, db.getScheduledCardsByIds(listOf(ids[0])).single().cycleCorrect)
            assertNotEquals(ExerciseType.HANZI_TO_PINYIN, db.getTrainingSession()!!.exerciseType)
        } finally { clear(); db.close(); directory.deleteRecursively() }
    }
}
