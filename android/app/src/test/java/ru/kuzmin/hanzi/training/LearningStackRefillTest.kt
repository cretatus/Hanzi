package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class LearningStackRefillTest {
    private val now = 1_000L
    private fun learning(id: Long) = ScheduledCard(id, CardStatus.LEARNING)
    private fun learned(id: Long) = ScheduledCard(id, CardStatus.REVIEW_WAITING, nextReviewAt = now + 100)

    @Test fun failedWordsEnlargeTheStackUntilGraduationsFreeARealPlace() {
        val initial = (1L..20L).map(::learning)
        val failures = listOf(21L,22L,21L)
        val states = initial+listOf(learning(21),learning(22))
        val retained = retainLearningStack(initial.map { it.cardId },failures,states,now)
        assertEquals((1L..22L).toList(),retained.map { it.cardId })
        val available = (23L..25L).map(::learning)
        assertEquals(retained,mergeLearningStack(retained,available,20))
        val afterTwo = retained.drop(2)
        assertEquals(afterTwo,mergeLearningStack(afterTwo,available,20))
        val afterThree = retained.drop(3)
        assertEquals(afterThree+available.first(),mergeLearningStack(afterThree,available,20))
        val reopened = retainLearningStack(initial.map { it.cardId },failures,
            initial+listOf(learned(21),learning(22)),now)
        assertEquals(21,reopened.size)
        assertFalse(reopened.any { it.cardId==21L })
    }

    @Test fun cleanPhraseRefreshesOnlyAFutureTimerWithoutAddingProgressOrDoublingIt() {
        val day = 86_400_000L
        val card = learned(1).copy(nextReviewAt=now+day,reviewIntervalMillis=4*day,
            cycleCorrect=0,repeatLevel=3,successfulReviewCycles=3,totalCorrect=25,globalCorrectStreak=15)
        assertEquals(card.copy(nextReviewAt=now+4*day),card.refreshLearnedTimer(now))
        val due = card.copy(nextReviewAt=now)
        assertEquals(due,due.refreshLearnedTimer(now))
        assertEquals(learning(2),learning(2).refreshLearnedTimer(now))
    }

    @Test fun distractorsEarnAtMostTheConfiguredPregraduationCredit() {
        val config = SchedulerConfig()
        val third = learning(1).copy(cycleCorrect=3,totalCorrect=10)
        val fourth = phraseDistractorSuccess(third,config,now)
        assertEquals(4,fourth.cycleCorrect)
        assertEquals(11,fourth.totalCorrect)
        assertEquals(CardStatus.LEARNING,fourth.status)
        assertEquals(fourth,phraseDistractorSuccess(fourth,config,now))
        // A capped bonus cannot reduce progress already earned while debts remain.
        assertEquals(7,phraseDistractorSuccess(third.copy(cycleCorrect=7),config,now).cycleCorrect)
        assertEquals(6,phraseDistractorSuccess(third.copy(cycleCorrect=5),
            config.copy(correctAnswersPerCycle=7),now).cycleCorrect)
        assertEquals(ScheduledCard(9),phraseDistractorSuccess(ScheduledCard(9),config,now))
        val green = learned(2).copy(reviewIntervalMillis=400,nextReviewAt=now+100)
        assertEquals(green.copy(nextReviewAt=now+400),phraseDistractorSuccess(green,config,now))
    }

    @Test fun stackFailureIdsRemainUniqueAndIndependentOfCorrectionCompletion() {
        val queue = DeferredDrillQueue().includeStackFailure(1).includeStackFailure(2).includeStackFailure(1)
            .recordCorrection(1,ru.kuzmin.hanzi.data.ExerciseType.HANZI_TO_TRANSLATION).finishCorrection(1)
        assertEquals(listOf(1L,2L),queue.stackFailures)
        assertEquals(listOf(learning(2)),retainLearningStack(emptyList(),queue.stackFailures,listOf(learned(1),learning(2)),now))
    }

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
