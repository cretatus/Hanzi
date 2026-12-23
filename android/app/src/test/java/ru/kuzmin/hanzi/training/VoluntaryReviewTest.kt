package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class VoluntaryReviewTest {
    private val scheduler = CardScheduler()
    private val learned = ScheduledCard(1, CardStatus.REVIEW_WAITING, repeatLevel = 3,
        reviewIntervalMillis = 200, nextReviewAt = 200, globalCorrectStreak = 8,
        successfulReviewCycles = 4, totalCorrect = 12, totalPresentations = 14, totalErrors = 2)

    @Test fun successRestartsTheSameIntervalWithoutGraduationOrIntervalGrowth() {
        assertEquals(learned.copy(nextReviewAt = 300, globalCorrectStreak = 9, totalCorrect = 13,
            totalPresentations = 15), scheduler.answerVoluntaryReview(learned, true, 100))
    }

    @Test fun failureStartsRepairAtZeroWithoutReviewStartingCredit() {
        val failed = scheduler.answerVoluntaryReview(learned, false, 100)
        assertEquals(CardStatus.LEARNING, failed.status)
        assertEquals(0, failed.cycleCorrect)
        assertEquals(0, failed.globalCorrectStreak)
        assertEquals(0L, failed.nextReviewAt)
        assertEquals(1, failed.cycleErrors)
        assertEquals(3, failed.totalErrors)
        assertEquals(LearningOrigin.REVIEW, failed.learningOrigin)
        assertEquals(200L, failed.reviewIntervalMillis)
        assertEquals(1, scheduler.answer(failed, true, 101).cycleCorrect)
    }

    @Test fun legacyMasteredWordsReceiveAnnualTimersAndReturnToLearningOnError() {
        val mastered = learned.copy(status = CardStatus.MASTERED)
        assertEquals(CardStatus.REVIEW_WAITING, scheduler.answerVoluntaryReview(mastered, true, 100).status)
        assertEquals(CardStatus.LEARNING, scheduler.answerVoluntaryReview(mastered, false, 100).status)
        val noTimer = mastered.copy(reviewIntervalMillis = 0, nextReviewAt = 0)
        assertEquals(100+ANNUAL_REVIEW_INTERVAL_MILLIS, scheduler.answerVoluntaryReview(noTimer, true, 100).nextReviewAt)
    }

    @Test fun onlyCurrentlyLearnedCardsEnterTheVoluntaryQueue() {
        assertTrue(learned.isAvailableForVoluntaryReview(199))
        assertFalse(learned.isAvailableForVoluntaryReview(200))
        assertTrue(learned.copy(status = CardStatus.MASTERED).isAvailableForVoluntaryReview(500))
        assertFalse(learned.copy(status = CardStatus.NEW).isAvailableForVoluntaryReview(0))
        assertFalse(learned.copy(status = CardStatus.LEARNING).isAvailableForVoluntaryReview(0))
    }
}
