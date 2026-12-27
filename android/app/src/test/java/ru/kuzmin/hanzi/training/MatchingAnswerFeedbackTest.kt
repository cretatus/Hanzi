package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class MatchingAnswerFeedbackTest {
    @Test fun legacyOverflowIsBoundedButARealSuccessCanCompleteTheCycle() {
        assertEquals(4, pendingMatchingCount(1, mapOf(1L to 12), emptySet(), 5, null))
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
