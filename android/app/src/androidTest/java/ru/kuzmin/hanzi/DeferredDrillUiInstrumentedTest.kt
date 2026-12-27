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

    @Test fun newLaunchAndLeavingTrainingDiscardPlansWithoutResettingProgress() {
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
            val states = db.getScheduledCardsByIds(cards.map { it.id }).map {
                if(it.cardId==cards.last().id) it.copy(status=CardStatus.REVIEW_WAITING,
                    nextReviewAt=System.currentTimeMillis()+86_400_000,reviewIntervalMillis=86_400_000)
                else it.copy(status = CardStatus.LEARNING)
            }
            db.saveScheduledCards(states)
            db.saveTrainingSettings(TrainingSettings(0,4,autoPronounce=false))
            db.savePhrase(DictionaryPhrase(setId=set,textKey="fresh-session",number=1,
                content="猫狗马牛。",pinyin="māo gǒu mǎ niú",translation="Новая очередь фраз",construction="",
                exerciseData=mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("","",orderingTokens=cards.map { it.hanzi }))),
                cards.map { it.id })
            db.saveStudyOrder(db.getStudyOrder().map { it.copy(enabled=it.setId==set) })
            val first = DeferredDrillItem(a, ExerciseType.HANZI_TO_TRANSLATION)
            val second = DeferredDrillItem(b, ExerciseType.HANZI_TO_TRANSLATION)
            fun stalePlan() {
                db.saveDeferredDrillQueue(DeferredDrillQueue().recordFailure(first).recordFailure(second)
                    .beginSeries(emptyList()).recordOrdinaryMatchingFailure(a).recordCorrection(b,ExerciseType.HANZI_TO_PINYIN))
                db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH,listOf(a,b),7,
                    WordMatchingBoard(listOf(a,b),listOf(b,a)).answer(a,a)))
            }
            stalePlan()
            fun display(database: HanziDatabase) {
                rule.runOnUiThread {
                    rule.activity.setContent { HanziTheme {
                        HanziApp(database,SystemTrainingClock)
                    } }
                }
            }
            display(db)
            fun start() {
                rule.onNodeWithTag("home.continue").performClick()
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.header").fetchSemanticsNodes().isNotEmpty() }
                assertEquals(DeferredDrillQueue(),db.loadDeferredDrillQueue())
                assertNull(db.getTrainingSession()?.matchingBoard)
            }
            start()
            val before=db.getScheduledCardsByIds(cards.map { it.id })
            stalePlan()
            assertNotNull(db.loadDeferredDrillQueue().seriesIds)
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithTag("home.continue").assertExists()
            assertEquals(DeferredDrillQueue(),db.loadDeferredDrillQueue())
            assertNull(db.getTrainingSession())
            assertEquals(before,db.getScheduledCardsByIds(cards.map { it.id }))
            stalePlan() // Abrupt process interruption can leave an old plan on disk.
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            db = HanziDatabase(context)
            display(db)
            start()
            assertEquals(before,db.getScheduledCardsByIds(cards.map { it.id }))
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.learn.$set"))
            rule.onNodeWithTag("dictionary.learn.$set").performClick()
            stalePlan()
            rule.onNodeWithTag("learn.newPhrases").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.question").assertTextEquals("Новая очередь фраз")
            assertEquals(DeferredDrillQueue(),db.loadDeferredDrillQueue())
            assertEquals(before,db.getScheduledCardsByIds(cards.map { it.id }))
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test fun wrongAnswerChangesIndividualTypeForTheSameCard() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir,"different-correction-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory,name) }
        val db = HanziDatabase(context)
        try {
            val set = db.createSet("Different correction","")
            val ids = listOf("猫","狗","马","牛","羊").mapIndexed { i, hanzi -> db.addCard(set,hanzi,"reading$i","перевод $i","") }
            val states = db.getScheduledCardsByIds(ids).map { it.copy(status=CardStatus.LEARNING) }
            db.saveScheduledCards(states)
            db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,listOf(ids.first()),0))
            rule.runOnUiThread { rule.activity.setContent { HanziTheme {
                Training(db.getCards(set),states,1,set,null,"Different correction",LocalTrainingMode.WORDS,
                    false,emptyList(),PhraseVocabulary(),SchedulerConfig(),3,false,"ru",db,SystemTrainingClock,{},{})
            } } }
            fun failAndContinue() {
                val wrong = (0..4).first { rule.onAllNodesWithTag("training.answer.$it").fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithTag("training.answer.$wrong").performClick()
                rule.onNodeWithTag("training.next").performClick()
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.answer.correct").fetchSemanticsNodes().isNotEmpty() }
            failAndContinue()
            rule.waitUntil(20_000) { db.loadDeferredDrillQueue().corrections.firstOrNull()?.failedType == ExerciseType.HANZI_TO_TRANSLATION }
            rule.onNodeWithTag("training.card.${ids.first()}").assertExists()
            rule.onNodeWithText(ExerciseType.HANZI_TO_PINYIN.prompt).assertExists()
            failAndContinue()
            rule.waitUntil(20_000) { db.loadDeferredDrillQueue().corrections.firstOrNull()?.failedType == ExerciseType.HANZI_TO_PINYIN }
            rule.onNodeWithTag("training.card.${ids.first()}").assertExists()
            rule.onNodeWithText(ExerciseType.HANZI_TO_TRANSLATION.prompt).assertExists()
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }
}
