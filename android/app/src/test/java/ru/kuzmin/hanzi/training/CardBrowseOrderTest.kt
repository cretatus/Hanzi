package ru.kuzmin.hanzi.training

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CardBrowseOrderTest {
    private val now = 10_000L

    @Test fun learnedTimersPrecedeActiveThenDueThenNew() {
        val states = listOf(
            ScheduledCard(1), ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = now + 10),
            ScheduledCard(3, CardStatus.LEARNING),
            ScheduledCard(4, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now),
            ScheduledCard(5, CardStatus.REVIEW_WAITING, nextReviewAt = now + 100),
            ScheduledCard(6, CardStatus.MASTERED),
        ).associateBy { it.cardId }
        assertEquals(listOf(6L, 5L, 2L, 3L, 4L, 1L), cardBrowseOrder((1L..6L).toList(), states, now))
    }

    @Test fun dueReviewsMatchTheSchedulerWeightsAndFifo() {
        val states = (1L..60L).map { ScheduledCard(it, CardStatus.REVIEW_WAITING,
            repeatLevel = (it % 5).toInt() + 1, nextReviewAt = now - 1, enqueuedAt = 60 - it) }
        val expected = CardScheduler(SchedulerConfig(workingStackSize = 60, studyShare = 0.0))
            .buildWorkingStack(states, now).map { it.cardId }
        assertEquals(expected, cardBrowseOrder(states.map { it.cardId }.shuffled(Random(4)), states.associateBy { it.cardId }, now))
        assertTrue(states.all { it.status == CardStatus.REVIEW_WAITING })
    }

    @Test fun stableGroupsAndMissingSchedulesKeepTheirOriginalOrder() {
        val states = listOf(ScheduledCard(9, CardStatus.LEARNING), ScheduledCard(3, CardStatus.LEARNING),
            ScheduledCard(8), ScheduledCard(2)).associateBy { it.cardId }
        assertEquals(listOf(9L, 3L, 8L, 7L, 2L), cardBrowseOrder(listOf(8, 9, 7, 3, 2), states, now))
    }

    @Test fun expiryMovesTheCardFromGreenToTheDueQueue() {
        val states = listOf(ScheduledCard(1, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1),
            ScheduledCard(2, CardStatus.LEARNING)).associateBy { it.cardId }
        assertEquals(listOf(1L, 2L), cardBrowseOrder(listOf(1, 2), states, now))
        assertEquals(listOf(2L, 1L), cardBrowseOrder(listOf(1, 2), states, now + 1))
    }

    @Test fun compactTimersDoNotShowZeroForAnActiveTimer() {
        assertEquals("1 мин.", cardReviewTimer(1))
        assertEquals("1 ч 30 мин.", cardReviewTimer(90 * 60_000L))
        assertEquals("2 д. 3 ч", cardReviewTimer(51 * 60 * 60_000L))
        assertEquals("2 d 3 h", cardReviewTimer(51 * 60 * 60_000L, english = true))
    }
}
