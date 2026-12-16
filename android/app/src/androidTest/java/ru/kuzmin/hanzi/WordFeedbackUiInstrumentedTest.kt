package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class WordFeedbackUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun fiveCharacterFeedbackFitsBothFontsAndDueMatchingBadgesShowThreeThenFourOrZero() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "word-feedback-${System.nanoTime()}").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val db = HanziDatabase(object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) },
            MutableTrainingClock(now))
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            val set = db.createSet("Word feedback fixture", "")
            val id = db.addCard(set, "一二三四五", "yī èr sān sì wǔ", "от одного до пяти", "")
            db.saveScheduledCards(listOf(ScheduledCard(id, CardStatus.LEARNING, cycleCorrect = 2)))
            db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION, listOf(id), 0))
            val cards = db.getCards(set)
            val schedules = db.getScheduledTrainingCards(7, set)
            rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
                Surface(Modifier.fillMaxSize().padding(padding)) {
                    Training(cards, schedules, 7, set, null, null, LocalTrainingMode.WORDS,
                        false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru", db,
                        MutableTrainingClock(now), {}, {})
                }
            } } } }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.answer.correct").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.answer.correct").assertIsDisplayed().performClick()
            rule.onNodeWithTag("training.word.replay").assertIsDisplayed().assertContentDescriptionEquals("Озвучить слово")
            for (tag in listOf("hanzi.comparison.printed", "hanzi.comparison.handwritten")) {
                rule.onNodeWithTag(tag).assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertEquals(1, layouts.single().lineCount)
                assertFalse(layouts.single().hasVisualOverflow)
                assertEquals("一二三四五", layouts.single().layoutInput.text.text)
            }
            clear()
            val ids = (0 until 8).map { i -> db.addCard(set, (0x9F90 + i).toChar().toString().repeat(2), "test$i", "значение$i", "") }
            db.saveScheduledCards(ids.mapIndexed { i, card -> ScheduledCard(card,
                if (i < 2) CardStatus.REVIEW_WAITING else CardStatus.LEARNING,
                cycleCorrect = if (i < 2) 0 else 2, nextReviewAt = now - 1) })
            val field = db.getCardsByIds(ids)
            rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
                Surface(Modifier.fillMaxSize().padding(padding)) {
                    var states by remember { mutableStateOf(db.getScheduledCardsByIds(ids).associateBy { it.cardId }) }
                    var board by remember { mutableStateOf(WordMatchingBoard(ids, ids.reversed())) }
                    WordMatchingExercise(field, null, board, false, {}, {}, {}, {},
                        onPair = { left, right, after ->
                            states = states + db.recordWordMatchingPair(left, right, CardScheduler(), now, allowLearned = true).associateBy { it.cardId }
                            board = after
                            true
                        }, onNext = {}, onUnavailable = {},
                        correctCounts = matchingCycleCorrectCounts(states.values, 5, now, 3),
                        learnedIds = learnedMatchingWordIds(states.values, now))
                }
            } } } }
            rule.onNodeWithTag("matching.count.${ids[0]}", useUnmergedTree = true).assertTextEquals("3")
            rule.onNodeWithTag("matching.count.${ids[1]}", useUnmergedTree = true).assertTextEquals("3")
            rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.count.${ids[0]}", useUnmergedTree = true).assertTextEquals("4")
            assertEquals(4, db.getScheduledCardsByIds(listOf(ids[0])).single().cycleCorrect)
            rule.onNodeWithTag("matching.word.${ids[1]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[2]}").performClick()
            rule.onNodeWithTag("matching.count.${ids[1]}", useUnmergedTree = true).assertTextEquals("0")
            assertEquals(0, db.getScheduledCardsByIds(listOf(ids[1])).single().cycleCorrect)
        } finally { clear(); db.close(); directory.deleteRecursively() }
    }
}
