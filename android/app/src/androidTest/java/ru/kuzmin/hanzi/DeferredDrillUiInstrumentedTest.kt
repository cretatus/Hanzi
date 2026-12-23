package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class DeferredDrillUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun drawingHintImmediatelyQueuesTheExercise() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "hint-deferred-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val db = HanziDatabase(context)
        try {
            val set = db.createSet("Drawing deferred", "")
            val id = db.addCard(set, "木木", "mù mù", "дерево", "")
            val states = db.getScheduledCardsByIds(listOf(id)).map { it.copy(status = CardStatus.LEARNING) }
            db.saveScheduledCards(states)
            val item = DeferredDrillItem(id, ExerciseType.WRITE_HANZI)
            db.saveDeferredDrillQueue(DeferredDrillQueue().recordFailure(item).beginSeries(emptyList()))
            rule.runOnUiThread {
                rule.activity.setContent { HanziTheme {
                    Training(db.getCards(set), states, 1, null, set, "Drawing deferred", LocalTrainingMode.WORDS,
                        false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru",
                        db, SystemTrainingClock, {}, {}, wordDrillIds = listOf(id))
                } }
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Подсказать").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Подсказать").performScrollTo().performClick()
            assertEquals(listOf(item), db.loadDeferredDrillQueue().pending)
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun matchingErrorQueuesBothCardsForOrdinaryTrainingWithoutExtraSeries() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "matching-deferred-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val db = HanziDatabase(context)
        try {
            val set = db.createSet("Matching deferred", "")
            val ids = (0 until 12).map { index ->
                db.addCard(set, (0x4e00 + index).toChar().toString(), "test$index", "значение $index", "")
            }
            val states = db.getScheduledCardsByIds(ids).map { it.copy(status = CardStatus.LEARNING) }
            db.saveScheduledCards(states)
            val board = ids.take(7)
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, listOf(ids.last()), 0,
                WordMatchingBoard(board, board.reversed()), PhraseMatchingQueue(board, requiredIds = board.take(3))))
            rule.runOnUiThread {
                rule.activity.setContent { HanziTheme {
                    Training(db.getCards(set), states, 1, set, null, "Matching deferred", LocalTrainingMode.WORDS,
                        false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru",
                        db, SystemTrainingClock, {}, {})
                } }
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.word.${board.first()}").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("matching.word.${board[0]}").performClick()
            rule.onNodeWithTag("matching.translation.${board[1]}").performClick()
            val expected = board.take(2).map { OrdinaryMatchingRetry(it) }
            rule.waitUntil(20_000) { db.loadDeferredDrillQueue().ordinary.containsAll(expected) }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
            for (id in board) {
                rule.onNodeWithTag("matching.word.$id").performClick()
                rule.onNodeWithTag("matching.translation.$id").performClick()
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
            }
            rule.onNodeWithTag("matching.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.header").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.wordDrill").assertDoesNotExist()
            assertEquals(expected, db.loadDeferredDrillQueue().ordinary)
            assertNull(db.loadDeferredDrillQueue().seriesIds)
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun interruptedSeriesRestoresExercisesAndTheMistakeQueue() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "deferred-ui-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        var db = HanziDatabase(context)
        try {
            val set = db.createSet("Deferred UI", "")
            val a = db.addCard(set, "猫", "māo", "кошка", "")
            val b = db.addCard(set, "狗", "gǒu", "собака", "")
            db.addCard(set, "马", "mǎ", "лошадь", "")
            db.addCard(set, "牛", "niú", "корова", "")
            val cards = db.getCards(set)
            val states = db.getScheduledCardsByIds(cards.map { it.id }).map { it.copy(status = CardStatus.LEARNING) }
            db.saveScheduledCards(states)
            val first = DeferredDrillItem(a, ExerciseType.HANZI_TO_TRANSLATION)
            val second = DeferredDrillItem(b, ExerciseType.HANZI_TO_TRANSLATION)
            db.saveDeferredDrillQueue(DeferredDrillQueue().recordFailure(first).recordFailure(second).beginSeries(emptyList()))
            fun display(database: HanziDatabase) {
                rule.runOnUiThread {
                    rule.activity.setContent { HanziTheme {
                        Training(cards, states, 1, null, set, "Deferred UI", LocalTrainingMode.WORDS,
                            false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru",
                            database, SystemTrainingClock, {}, {}, wordDrillIds = listOf(a,b))
                    } }
                }
            }
            display(db)
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$a").fetchSemanticsNodes().isNotEmpty() }
            val wrongIndex = (0..5).first { index -> rule.onAllNodesWithTag("training.answer.$index").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.answer.$wrongIndex").performClick()
            rule.waitUntil(20_000) { db.loadDeferredDrillQueue().pending.contains(first) }
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.loadDeferredDrillQueue().seriesIds == listOf(b) }
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            db = HanziDatabase(context)
            assertEquals(listOf(first), db.loadDeferredDrillQueue().pending)
            assertEquals(listOf(b), db.loadDeferredDrillQueue().seriesIds)
            display(db)
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$b").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }
}
