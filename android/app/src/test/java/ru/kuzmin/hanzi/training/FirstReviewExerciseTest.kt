package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseAnswerStats
import ru.kuzmin.hanzi.data.ExerciseType

class FirstReviewExerciseTest {
    @Test fun lowestSuccessRatioWinsRatherThanLargestNumberOfErrors() {
        assertEquals(ExerciseType.HANZI_TO_PINYIN, worstReviewExercise(listOf(
            ExerciseAnswerStats("HANZI_TO_TRANSLATION", 90, 10),
            ExerciseAnswerStats("HANZI_TO_PINYIN", 1, 3)), ExerciseType.entries))
    }
    @Test fun unavailableMatchingUnknownAndUntriedTypesCannotWin() {
        val stats = listOf(ExerciseAnswerStats("AUDIO_TO_HANZI", 0, 100),
            ExerciseAnswerStats("WORD_MATCH", 0, 100), ExerciseAnswerStats("WORD_PINYIN_MATCH", 0, 100),
            ExerciseAnswerStats("unknown", 0, 100), ExerciseAnswerStats("HANZI_TO_PINYIN", 0, 0),
            ExerciseAnswerStats("HANZI_TO_TRANSLATION", 3, 1))
        assertEquals(ExerciseType.HANZI_TO_TRANSLATION,
            worstReviewExercise(stats, listOf(ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH,
                ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TRANSLATION)))
        assertNull(worstReviewExercise(emptyList(), ExerciseType.entries))
    }
    @Test fun equalRatiosUseMoreErrorsThenStableTypeOrderAndAvoidIntegerOverflow() {
        val stats = listOf(ExerciseAnswerStats("HANZI_TO_TRANSLATION", 1, 1), ExerciseAnswerStats("HANZI_TO_PINYIN", 2, 2))
        assertEquals(ExerciseType.HANZI_TO_PINYIN, worstReviewExercise(stats, ExerciseType.entries))
        assertEquals(ExerciseType.HANZI_TO_TRANSLATION, worstReviewExercise(
            stats.map { it.copy(correct = Int.MAX_VALUE, errors = Int.MAX_VALUE) }, ExerciseType.entries))
    }
    @Test fun matchingKeepsTheReservationAndDoesNotPreventOrdinaryGraduation() {
        val scheduler = CardScheduler()
        var card = scheduler.beginCycle(ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = 10,
            reviewIntervalMillis = 1000, successfulReviewCycles = 1))
        assertTrue(card.reviewFirstPending)
        assertEquals(3, card.cycleCorrect)
        card = scheduler.answerPhraseMatching(card, true, 11)
        assertTrue(card.reviewFirstPending)
        assertEquals(4, card.cycleCorrect)
        card = scheduler.answerPhraseMatching(card, true, 12)
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertTrue(card.reviewFirstPending)
        assertFalse(scheduler.returnToNewQueue(card, 13).reviewFirstPending)
        assertFalse(scheduler.scheduleManualReview(card, 1000, 13).reviewFirstPending)
    }
    @Test fun errorInMatchingOfAnAlreadyDueWordAlsoReservesAnIndividualReview() {
        val result = CardScheduler().answerPhraseMatching(ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = 10), false, 11)
        assertEquals(0, result.cycleCorrect)
        assertTrue(result.reviewFirstPending)
    }
}
