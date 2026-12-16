package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class LocalTrainingCompletionTest {
    private val now = 1000L
    private val active = ScheduledCard(1, status = CardStatus.LEARNING, cycleCorrect = 4)
    private val learned = CardScheduler().answer(active, true, now)
    private fun complete(vararg others: ScheduledCard) = localWordsCompletedAfterAnswer(
        (listOf(1L) + others.map { it.cardId }).toSet(), mapOf(1L to active),
        (listOf(learned) + others).associateBy { it.cardId }, now,
    )

    @Test fun completesDespiteUnfinishedGeneralQueue() {
        assertTrue(localWordsCompletedAfterAnswer(setOf(1), mapOf(1L to active),
            mapOf(1L to learned, 9L to ScheduledCard(9, status = CardStatus.LEARNING)), now))
    }
    @Test fun newActiveOrDueLocalCardsBlockCompletion() {
        assertFalse(complete(ScheduledCard(2)))
        assertFalse(complete(active.copy(cardId = 2)))
        assertFalse(complete(learned.copy(cardId = 2, nextReviewAt = now)))
        assertFalse(complete(learned.copy(cardId = 2, nextReviewAt = now - 1)))
        assertFalse(localWordsCompletedAfterAnswer(setOf(1, 2), mapOf(1L to active), mapOf(1L to learned), now))
    }
    @Test fun waitingAndMasteredLocalCardsAreGreen() {
        assertTrue(complete(learned.copy(cardId = 2)))
        assertTrue(complete(ScheduledCard(2, status = CardStatus.MASTERED)))
    }
    @Test fun noCompletionWithoutNewLocalSuccess() {
        assertFalse(localWordsCompletedAfterAnswer(emptySet(), emptyMap(), emptyMap(), now))
        assertFalse(localWordsCompletedAfterAnswer(setOf(1), mapOf(1L to learned), mapOf(1L to learned), now))
        assertFalse(localWordsCompletedAfterAnswer(setOf(1), mapOf(1L to active),
            mapOf(1L to CardScheduler().answer(active, false, now)), now))
        assertFalse(localWordsCompletedAfterAnswer(setOf(1), mapOf(1L to active.copy(cycleCorrect = 1)),
            mapOf(1L to active.copy(cycleCorrect = 2)), now))
    }
    @Test fun simultaneousPhraseCreditsCompleteAllLocalWords() {
        val before = listOf(active, active.copy(cardId = 2)).associateBy { it.cardId }
        val after = before.mapValues { CardScheduler().answer(it.value, true, now) }
        assertTrue(localWordsCompletedAfterAnswer(before.keys, before, after, now))
    }
    @Test fun respectsConfiguredThresholdAndReviewStartingCredit() {
        val scheduler = CardScheduler(SchedulerConfig(correctAnswersPerCycle = 4))
        val before = scheduler.beginCycle(active.copy(status = CardStatus.REVIEW_WAITING))
        assertEquals(3, before.cycleCorrect)
        assertTrue(localWordsCompletedAfterAnswer(setOf(1), mapOf(1L to before),
            mapOf(1L to scheduler.answer(before, true, now)), now))
    }
}
