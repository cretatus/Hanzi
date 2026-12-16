package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ReviewStartingCreditTest {
    private val now = 1_000_000L
    private val waiting = ScheduledCard(
        1, CardStatus.REVIEW_WAITING, repeatLevel = 1, reviewIntervalMillis = 3_600_000,
        nextReviewAt = now, totalCorrect = 5, totalPresentations = 5, globalCorrectStreak = 5,
    )

    @Test fun defaultReviewNeedsTwoRealCorrectAnswersAndDoesNotFabricateStatistics() {
        val scheduler = CardScheduler()
        var card = scheduler.buildWorkingStack(listOf(waiting), now).single()
        assertEquals(3, card.cycleCorrect)
        assertEquals(5, card.totalCorrect)
        assertEquals(5, card.globalCorrectStreak)
        assertEquals(5, card.totalPresentations)
        card = scheduler.answer(card, true, now)
        assertEquals(4, card.cycleCorrect)
        assertEquals(CardStatus.LEARNING, card.status)
        card = scheduler.answer(card, true, now)
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertEquals(7, card.totalCorrect)
        assertEquals(7, card.totalPresentations)
        assertEquals(7, card.globalCorrectStreak)
        assertEquals(7_200_000L, card.reviewIntervalMillis)
    }

    @Test fun anyErrorRequiresFiveSuccessesAndNeverGrantsTheStartingCreditAgain() {
        val scheduler = CardScheduler()
        var card = scheduler.answer(scheduler.beginCycle(waiting), true, now)
        card = scheduler.answer(card, false, now)
        assertEquals(0, card.cycleCorrect)
        assertEquals(0, card.globalCorrectStreak)
        card = scheduler.buildWorkingStack(listOf(card), now).single()
        assertEquals(0, scheduler.beginCycle(card).cycleCorrect)
        repeat(4) { card = scheduler.answer(card, true, now) }
        assertEquals(CardStatus.LEARNING, card.status)
        assertEquals(4, card.cycleCorrect)
        card = scheduler.answer(card, true, now)
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertEquals(1, card.repeatLevel)
    }

    @Test fun zeroKeepsThePreviousFullReviewCycleAndNewWordsAlwaysStartAtZero() {
        val scheduler = CardScheduler(SchedulerConfig(reviewStartingCorrectAnswers = 0))
        var card = scheduler.beginCycle(waiting)
        assertEquals(0, card.cycleCorrect)
        repeat(4) { card = scheduler.answer(card, true, now) }
        assertEquals(CardStatus.LEARNING, card.status)
        assertEquals(CardStatus.REVIEW_WAITING, scheduler.answer(card, true, now).status)
        assertEquals(0, CardScheduler().beginCycle(ScheduledCard(2)).cycleCorrect)
    }

    @Test fun thresholdOneAndConfigValidationCannotCreateAnAlreadyCompletedCycle() {
        val config = SchedulerConfig(correctAnswersPerCycle = 1)
        assertEquals(0, config.reviewStartingCorrectAnswers)
        val scheduler = CardScheduler(config)
        assertEquals(CardStatus.REVIEW_WAITING, scheduler.answer(scheduler.beginCycle(waiting), true, now).status)
        assertThrows(IllegalArgumentException::class.java) { SchedulerConfig(reviewStartingCorrectAnswers = 5) }
        assertThrows(IllegalArgumentException::class.java) { SchedulerConfig(reviewStartingCorrectAnswers = -1) }
        assertEquals(1, SchedulerConfig(correctAnswersPerCycle = 2).reviewStartingCorrectAnswers)
    }

    @Test fun customCreditIsOnlyGrantedWhenTheReviewBecomesAvailable() {
        val scheduler = CardScheduler(SchedulerConfig(reviewStartingCorrectAnswers = 4))
        assertTrue(scheduler.buildWorkingStack(listOf(waiting), now - 1).isEmpty())
        val card = scheduler.buildWorkingStack(listOf(waiting), now).single()
        assertEquals(4, card.cycleCorrect)
        assertEquals(CardStatus.REVIEW_WAITING, scheduler.answer(card, true, now).status)
        val active = card.copy(cycleCorrect = 2, cycleErrors = 1)
        assertEquals(active, scheduler.beginCycle(active))
    }
}
