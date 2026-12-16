package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class WordChoiceFeedbackTest {
    private val config = SchedulerConfig()
    @Test fun activeDistractorLosesOneCreditRatherThanItsWholeCycle() {
        val original = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 4, globalCorrectStreak = 8,
            totalPresentations = 12, totalErrors = 2, reviewIntervalMillis = 1000)
        val after = confusedChoiceResult(original, config, 100)
        assertEquals(3, after.cycleCorrect)
        assertEquals(0, after.globalCorrectStreak)
        assertEquals(3, after.totalErrors)
        assertEquals(original.reviewIntervalMillis, after.reviewIntervalMillis)
        assertEquals(0, confusedChoiceResult(original.copy(cycleCorrect = 0), config, 100).cycleCorrect)
    }
    @Test fun learnedDistractorStartsConfiguredReviewIncludingMastered() {
        listOf(CardStatus.REVIEW_WAITING, CardStatus.MASTERED).forEach { status ->
            val after = confusedChoiceResult(ScheduledCard(1, status, nextReviewAt = 200, reviewIntervalMillis = 1000), config, 100)
            assertEquals(CardStatus.LEARNING, after.status)
            assertEquals(3, after.cycleCorrect)
            assertEquals(LearningOrigin.REVIEW, after.learningOrigin)
            assertTrue(after.reviewFirstPending)
            assertEquals(0L, after.nextReviewAt)
        }
        assertEquals(1, confusedChoiceResult(ScheduledCard(1, CardStatus.MASTERED),
            config.copy(correctAnswersPerCycle = 4, reviewStartingCorrectAnswers = 1), 100).cycleCorrect)
    }
    @Test fun dueReviewLosesOneFromStartingCreditButNewWordStaysNew() {
        assertEquals(2, confusedChoiceResult(ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = 100), config, 100).cycleCorrect)
        val fresh = ScheduledCard(1)
        assertEquals(fresh, confusedChoiceResult(fresh, config, 100))
    }
    @Test fun optionSubtitlesExplainTheOtherFields() {
        val card = HanziCard(1, "茶", "chá", "чай")
        assertEquals("茶 · chá", wordChoiceDetails(ExerciseType.HANZI_TO_TRANSLATION, card))
        assertEquals("茶 · чай", wordChoiceDetails(ExerciseType.TRANSLATION_TO_PINYIN, card))
        assertEquals("chá · чай", wordChoiceDetails(ExerciseType.PINYIN_TO_HANZI, card))
        assertEquals("", wordChoiceDetails(ExerciseType.SENTENCE_GAP, card))
    }
    @Test fun visibleTextDoesNotRevealDetailsBeforeAnAnswer() {
        val card = HanziCard(1, "茶", "chá", "чай")
        val q = TrainingQuestion(card, ExerciseType.HANZI_TO_TRANSLATION, "茶", "чай", listOf("чай"), optionCards = mapOf("чай" to card))
        assertFalse(exerciseScreenText(q, null, emptyList(), false).contains("chá"))
        assertTrue(exerciseScreenText(q, "чай", emptyList(), false).contains("чай — 茶 · chá"))
    }
}
