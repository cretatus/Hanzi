package ru.kuzmin.hanzi

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class LocalTrainingCompletionUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun reviewCompletionNotifiesAgainOnNextDueCycleAndCanReturnHome() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val set = db.createSet("Повторение локального словаря", "")
            val id = db.addCard(set, "local-completion", "fù xí", "Повторение", "")
            val clock = MutableTrainingClock(System.currentTimeMillis())
            val schedulerConfig = SchedulerConfig(workingStackSize = 1, correctAnswersPerCycle = 5,
                reviewStartingCorrectAnswers = 3)
            var returned = false
            fun open() {
                val initial = db.getCards(set)
                val schedules = db.getLocalScheduledTrainingCards(set)
                rule.runOnUiThread { rule.activity.setContent { HanziTheme {
                    Training(initial, schedules, 1, null, set, "Повторение локального словаря",
                        LocalTrainingMode.WORDS, true, emptyList(), PhraseVocabulary(), schedulerConfig,
                        3, false, "ru", db, clock, { returned = true }, {})
                } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$id").fetchSemanticsNodes().isNotEmpty() }
            }
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(id)).map {
                it.copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = clock.nowMillis() - 1,
                    reviewIntervalMillis = schedulerConfig.minIntervalMillis,
                    repeatLevel = 1, successfulReviewCycles = 1, totalCorrect = 5)
            })
            repeat(2) { cycle ->
                open()
                assertEquals(3, db.getScheduledCardsByIds(listOf(id)).single().cycleCorrect)
                rule.onNodeWithTag("training.local.completed").assertDoesNotExist()
                repeat(2) { answer ->
                    rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
                    rule.onNodeWithTag("training.next").performScrollTo().performClick()
                    if (answer == 0) {
                        // Database work runs outside Compose's idle tracking. Wait for
                        // the next unanswered question before sending the next answer.
                        rule.waitUntil(20_000) {
                            db.getScheduledCardsByIds(listOf(id)).single().cycleCorrect == 4 &&
                                rule.onAllNodes(hasTestTag("training.next") and isNotEnabled()).fetchSemanticsNodes().isNotEmpty()
                        }
                        rule.onNodeWithTag("training.local.completed").assertDoesNotExist()
                        assertEquals(CardStatus.LEARNING, db.getScheduledCardsByIds(listOf(id)).single().status)
                    }
                }
                try {
                    rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.local.completed").fetchSemanticsNodes().isNotEmpty() }
                } catch (error: Throwable) {
                    throw AssertionError("cycle=$cycle schedule=${db.getScheduledCardsByIds(listOf(id))}; " +
                        rule.onRoot().printToString(), error)
                }
                assertEquals(CardStatus.REVIEW_WAITING, db.getScheduledCardsByIds(listOf(id)).single().status)
                if (cycle == 0) {
                    rule.onNodeWithText("Продолжить тренировку").performClick()
                    rule.onNodeWithTag("training.local.completed").assertDoesNotExist()
                    rule.runOnUiThread { rule.activity.setContent {} }
                    rule.waitForIdle()
                    clock.advanceBy(db.getScheduledCardsByIds(listOf(id)).single().nextReviewAt - clock.nowMillis() + 1)
                } else {
                    rule.onNodeWithText("К словарям").performClick()
                    assertTrue(returned)
                }
            }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
