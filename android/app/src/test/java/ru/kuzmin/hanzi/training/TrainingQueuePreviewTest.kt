package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class TrainingQueuePreviewTest {
    @Test fun correctionKeepsParentQueueIncludingAnExternalCard() {
        val parent = TrainingQueueContext(listOf(1, 2, 3), listOf(2, 3, 1), "Словарь")
        val context = correctionQueueContext(parent, 9)
        val preview = trainingQueuePreview(context, 9, false)
        assertEquals("Словарь", context.dictionaryName)
        assertEquals(9L, preview.currentId)
        assertEquals(listOf(2L, 3L, 1L), preview.upcomingIds)
        assertTrue(preview.otherIds.isEmpty())
        assertEquals(parent.stackIds, correctionQueueContext(parent, 2).stackIds)
    }
    @Test fun preservesActualRoundAndSeparatesUnplannedCards() {
        val context = TrainingQueueContext(listOf(1, 2, 3, 4), listOf(2, 4, 1))
        val result = trainingQueuePreview(context, 2, false)
        assertEquals(2L, result.currentId)
        assertEquals(listOf(4L, 1L), result.upcomingIds)
        assertEquals(listOf(3L), result.otherIds)
        assertEquals(listOf(2L, 4L, 1L), context.roundIds)
    }

    @Test fun usesOnlyTheProvidedLocalOrGlobalStackWithoutDuplicates() {
        val result = trainingQueuePreview(TrainingQueueContext(listOf(20, 21, 21, 22), listOf(20, 9, 22, 22)), 20, false)
        assertEquals(listOf(22L), result.upcomingIds)
        assertEquals(listOf(21L), result.otherIds)
        assertFalse(9L in result.upcomingIds)
    }

    @Test fun wrongAnswerShowsImmediateRetryFirst() {
        val result = trainingQueuePreview(TrainingQueueContext(listOf(1, 2), listOf(1, 2)), 1, true)
        assertEquals(listOf(1L, 2L), result.upcomingIds)
        assertTrue(result.otherIds.isEmpty())
    }

    @Test fun lastCardDoesNotPretendToKnowTheNextShuffle() {
        val result = trainingQueuePreview(TrainingQueueContext(listOf(1, 2, 3), listOf(3)), 3, false)
        assertTrue(result.upcomingIds.isEmpty())
        assertEquals(listOf(1L, 2L), result.otherIds)
    }
}
