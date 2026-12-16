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

class TrainingQueueContentUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun missingSharedCardIsLoadedAfterAnswerBeforeNextQuestion() = runScenario(false)

    @Test fun missingSharedCardIsLoadedAfterManualDeferral() = runScenario(true)

    private fun runScenario(manualDeferral: Boolean) {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val ownSet = db.createSet("Queue content local", "")
            val commonSet = db.createSet("Queue content common", "")
            // This test exercises queue loading, not handwriting. Non-writing fixtures
            // keep random WRITE_HANZI selection from hiding the answer buttons.
            val ownId = db.addCard(ownSet, "queue-local", "cè shì běn dì", "Локальная карточка", "")
            val commonId = db.addCard(commonSet, "queue-shared", "cè shì wài bù", "Общая карточка", "")
            val initial = db.getCards(ownSet)
            val now = System.currentTimeMillis()
            val schedules = db.getScheduledCardsByIds(listOf(ownId, commonId)).map {
                it.copy(status = CardStatus.LEARNING, cycleCorrect = 4)
            }
            db.saveScheduledCards(schedules)
            // Simulates a queue addition absent from the initial content snapshot:
            // the local word owns the only place until its cycle finishes.
            rule.runOnUiThread {
                rule.activity.setContent {
                    HanziTheme {
                        Training(
                            initialCards = initial, scheduledCards = schedules,
                            firstHskLevel = 1, learningUserSetId = null,
                            localTrainingSetId = ownSet, localTrainingSetName = "Queue content local",
                            localTrainingMode = LocalTrainingMode.WORDS,
                            phraseTrainingUserTextsOnly = true, localTrainingPhrases = emptyList(),
                            localPhraseKnownCards = PhraseVocabulary(),
                            schedulerConfig = SchedulerConfig(workingStackSize = 1),
                            phraseCorrectAnswersRequired = 3, autoPronounce = false, languageCode = "ru",
                            db = db, clock = MutableTrainingClock(now), onBack = {}, onPhraseTrainingCompleted = {},
                        )
                    }
                }
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$ownId").fetchSemanticsNodes().isNotEmpty() }
            if (manualDeferral) {
                rule.onNodeWithText("⚙").performClick()
                rule.onNodeWithText("Освоена, проверить через неделю").performClick()
            } else {
                rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
                rule.onNodeWithTag("training.next").performScrollTo().performClick()
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.local.completed").fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithText("Словарь выучен").assertIsDisplayed()
                rule.onNodeWithText("Продолжить тренировку").performClick()
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$commonId").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.local.completed").assertDoesNotExist()
            rule.onNodeWithText("Все активные карточки ожидают следующего повторения.").assertDoesNotExist()
            assertEquals(CardStatus.REVIEW_WAITING, db.getScheduledCardsByIds(listOf(ownId)).single().status)
            assertEquals(4, db.getScheduledCardsByIds(listOf(commonId)).single().cycleCorrect)
            // Deferring this card empties the actual queue: the waiting message is now legitimate.
            rule.onNodeWithText("⚙").performClick()
            rule.onNodeWithText("Освоена, проверить через неделю").performClick()
            rule.waitUntil(20_000) {
                rule.onAllNodesWithText("Все активные карточки ожидают следующего повторения.").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }

    @Test fun lookupLoadsLocalizedContentInChunksWithoutChangingProgress() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val ids = db.getTextImportCards().take(1000).map { it.id }
            val first = ids.first()
            db.saveCardTranslation(first, "en", "Queue lookup translation")
            val before = db.getScheduledCardsByIds(ids)
            val cards = db.getCardsByIds(ids + first + Long.MAX_VALUE, "en")
            assertEquals(ids.toSet(), cards.map { it.id }.toSet())
            assertEquals(ids.size, cards.size)
            assertEquals("Queue lookup translation", cards.first { it.id == first }.translation)
            assertTrue(db.getCardsByIds(emptyList()).isEmpty())
            assertEquals(before, db.getScheduledCardsByIds(ids))
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
