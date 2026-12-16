package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class WritingHintTest {
    @Test fun hintSubtractsOneCreditAndPreservesAllOtherProgress() {
        val card = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 3, cycleErrors = 2,
            globalCorrectStreak = 8, totalPresentations = 20, totalCorrect = 15, totalErrors = 5,
            reviewIntervalMillis = 1000, reviewFirstPending = true, learningOrigin = LearningOrigin.REVIEW)
        assertEquals(card.copy(cycleCorrect = 2), writingHintResult(card))
        assertEquals(1, writingHintResult(writingHintResult(card)).cycleCorrect)
    }

    @Test fun zeroCreditNeverBecomesNegative() {
        val card = ScheduledCard(1, CardStatus.LEARNING)
        assertEquals(card, writingHintResult(card))
        assertEquals(0, writingHintResult(card.copy(cycleCorrect = 1)).cycleCorrect)
    }
}
