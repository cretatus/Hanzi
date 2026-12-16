package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class LearningStackRefillTest {
    private val now = 1_000L
    private fun learning(id: Long) = ScheduledCard(id, CardStatus.LEARNING)
    private fun learned(id: Long) = ScheduledCard(id, CardStatus.REVIEW_WAITING, nextReviewAt = now + 100)

    @Test fun onlyANewTransitionStartsRefill() {
        assertTrue(newlyLearnedCards(mapOf(1L to learning(1)), mapOf(1L to learned(1)), now))
        assertFalse(newlyLearnedCards(mapOf(1L to learned(1)), mapOf(1L to learned(1)), now))
        assertFalse(newlyLearnedCards(mapOf(1L to learning(1)), mapOf(1L to learning(1)), now))
        assertFalse(newlyLearnedCards(emptyMap(), mapOf(1L to learned(1)), now))
    }

    @Test fun dueReviewAndSeveralGraduationsAreDetected() {
        assertTrue(newlyLearnedCards(mapOf(1L to learned(1).copy(nextReviewAt = now)), mapOf(1L to learned(1)), now))
        assertTrue(newlyLearnedCards(mapOf(1L to learning(1), 2L to learning(2)),
            mapOf(1L to learned(1), 2L to ScheduledCard(2, CardStatus.MASTERED)), now))
    }

    @Test fun phraseRefreshKeepsOrderAndAppendsWithoutDuplicates() {
        assertEquals(listOf(3L, 2L, 4L), refreshNewPhraseQueue(listOf(3L, 1L, 2L),
            listOf(1L, 2L, 3L, 4L, 4L), setOf(1L), null) { it })
    }

    @Test fun mandatoryCorrectionSurvivesLearningItsWordsInMatching() {
        assertEquals(listOf(1L, 2L, 3L), refreshNewPhraseQueue(listOf(1L, 2L),
            listOf(1L, 3L), setOf(1L), 1L) { it })
    }
}
