package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*

class MatchingAnswerFeedbackTest {
    @Test fun matchingBadgeDisplaysAndPreviewsUniqueExerciseDebts() {
        val state = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect=5,
            exerciseDebts=listOf(SENTENCE_ORDER))
        fun label(pending: Pair<Long,Long>? = null, card: ScheduledCard = state,
            type: ru.kuzmin.hanzi.data.ExerciseType = WORD_MATCH) =
            pendingMatchingLabel(1,mapOf(1L to card.cycleCorrect),emptySet(),5,pending,3,card,type)
        assertEquals("5 (1)",label())
        assertEquals("6 (1)",label(1L to 1L))
        assertEquals("4 (2)",label(1L to 2L))
        val failed = state.withExerciseFailure(WORD_MATCH).copy(cycleCorrect=4)
        assertEquals("4 (2)",label(card=failed))
        assertEquals("3 (2)",label(1L to 2L,failed))
        assertEquals("3 (3)",label(1L to 2L,failed,WORD_PINYIN_MATCH))
        assertEquals("5",label(card=state.copy(exerciseDebts=emptyList())))
    }
    @Test fun activeCardsWithDebtCanExceedTheRequiredCount() {
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 5), emptySet(), 5, null))
        assertEquals(12, pendingMatchingCount(1, mapOf(1L to 12), emptySet(), 5, null))
        assertEquals(6, pendingMatchingCount(1, mapOf(1L to 5), emptySet(), 5, 1L to 1L))
        assertEquals(6, pendingMatchingCount(1, mapOf(1L to 6), emptySet(), 5, null))
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 6), emptySet(), 5, 1L to 2L))
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 4), emptySet(), 5, 1L to 1L))
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 12), setOf(1L), 5, null))
    }
    @Test fun successIsVisibleImmediatelyAndUsesTheConfiguredLimit() {
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 4), emptySet(), 5, 1L to 1L))
        assertEquals(6, pendingMatchingCount(1, mapOf(1L to 5), emptySet(), 6, 1L to 1L))
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 5), setOf(1L), 5, 1L to 1L))
    }
    @Test fun wrongPairPreviewsOnePointLossOnlyForItsTwoWords() {
        val counts = mapOf(1L to 4, 2L to 3, 3L to 2)
        assertEquals(3, pendingMatchingCount(1, counts, emptySet(), 5, 1L to 2L))
        assertEquals(2, pendingMatchingCount(2, counts, emptySet(), 5, 1L to 2L))
        assertEquals(2, pendingMatchingCount(3, counts, emptySet(), 5, 1L to 2L))
    }
    @Test fun endingOrRejectingThePendingAnswerUsesPersistedCounts() {
        assertEquals(4, pendingMatchingCount(1, mapOf(1L to 4), emptySet(), 5, null))
        assertEquals(5, pendingMatchingCount(1, mapOf(1L to 5), setOf(1L), 5, null))
    }
}
