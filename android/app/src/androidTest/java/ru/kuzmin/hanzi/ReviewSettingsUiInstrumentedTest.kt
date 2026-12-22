package ru.kuzmin.hanzi

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardStatus

class ReviewSettingsUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun reviewStartsAtThreeAndSliderFollowsTheWordThreshold() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val card = database.getCards(hsk.id).first()
            val setId = database.createSet("Review counter UI ${System.nanoTime()}", "")
            database.linkExistingCard(setId, card.id)
            val waiting = database.getScheduledCardsByIds(listOf(card.id)).single().copy(
                status = CardStatus.REVIEW_WAITING, repeatLevel = 1, reviewIntervalMillis = 3_600_000,
                nextReviewAt = 0, totalPresentations = 5, totalCorrect = 5,
            )
            database.saveScheduledCards(listOf(waiting))
            database.saveTrainingSettings(TrainingSettings(0, 5, autoPronounce = false, studyShare = 0.0))
            database.setApplicationLanguage(AppLanguage.RUSSIAN)
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.learn.$setId"))
            rule.onNodeWithTag("dictionary.learn.$setId").performClick()
            rule.onNodeWithText("Слова", useUnmergedTree = true).performClick()
            rule.waitUntil(30_000) { rule.onAllNodesWithTag("training.wordCycleCounter",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.wordCycleCounter",useUnmergedTree=true).assertTextEquals("3")
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithTag("home.learningMode").performClick()
            fun setProgress(tag: String, value: Float) {
                rule.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
            }
            fun reviewValue() = rule.onNodeWithTag("mode.reviewStartingCorrectAnswers").fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo].current
            setProgress("mode.wordCorrectAnswers", 2f)
            assertEquals(1f, reviewValue(), 0.001f)
            setProgress("mode.wordCorrectAnswers", 1f)
            assertEquals(0f, reviewValue(), 0.001f)
            rule.onNodeWithTag("mode.reviewStartingCorrectAnswers").assertIsNotEnabled()
            setProgress("mode.wordCorrectAnswers", 5f)
            setProgress("mode.reviewStartingCorrectAnswers", 0f)
            assertEquals(0f, reviewValue(), 0.001f)
            setProgress("mode.reviewStartingCorrectAnswers", 3f)
            rule.onNodeWithTag("mode.apply").performScrollTo().performClick()
            assertEquals(3, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            assertEquals(5, database.getTrainingSettings()!!.wordCorrectAnswersRequired)
        } finally {
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }
}
