package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ExerciseProgressTest {
    @org.junit.Test fun dailyPanelCountsUniqueCompletionsAndActualAndUpcomingReviews() {
        val progress = DailyWordProgress((1L..10L).toSet(), (11L..90L).toSet(), (101L..165L).toSet())
        val pending = (166L..265L).toSet()
        org.junit.Assert.assertEquals(90, progress.completedCount)
        org.junit.Assert.assertEquals(165, progress.reviewTotal(pending))
        org.junit.Assert.assertEquals(165, progress.reviewTotal(pending + 101L))
        val after = mapOf(166L to ScheduledCard(166L, CardStatus.LEARNING),
            300L to ScheduledCard(300L, CardStatus.REVIEW_WAITING, nextReviewAt = 1999),
            301L to ScheduledCard(301L, CardStatus.REVIEW_WAITING, nextReviewAt = 2000))
        val updated = pendingReviewsAfterAnswer(pending, after, 1000, 2000)
        org.junit.Assert.assertFalse(166L in updated)
        org.junit.Assert.assertTrue(300L in updated)
        org.junit.Assert.assertFalse(301L in updated)
    }
    @Test fun dailyBalanceSeparatesFirstLearningFromRepeatedAndExpiredCards() {
        val progress = DailyWordProgress(firstLearned = setOf(1), repeated = setOf(1, 2, 3), expired = setOf(2, 4, 5))
        assertEquals(-1, progress.balance)
        assertEquals(1, progress.newCount)
        assertEquals(3,progress.completedCount)
        assertEquals(2,progress.repeatedCount)
        assertEquals(3,progress.lossCount)
        assertEquals(progress.balance+progress.newCount,progress.netGrowth)
        val preview = progress.withCompletions(first = setOf(6), review = setOf(2, 7))
        assertEquals(0, preview.balance)
        assertEquals(2, preview.newCount)
        assertEquals(-1, progress.balance) // The pending answer does not mutate stored progress.
    }
    @Test fun phraseScaleSeparatesTheFullStageFromItsSuccessfulCompletion() {
        assertEquals(1,phraseHeaderProgress(0,12,false))
        assertEquals(2,phraseHeaderProgress(1,12,false))
        assertEquals(9,phraseHeaderProgress(8,12,false))
        assertEquals(12,phraseHeaderProgress(9,12,false))
        assertEquals(12,phraseHeaderProgress(12,12,false))
        assertEquals(13,phraseHeaderProgress(9,12,true))
        assertEquals(2,phraseHeaderProgress(0,2,false))
        assertEquals(3,phraseHeaderProgress(0,3,false))
        assertEquals(4,phraseHeaderProgress(1,3,true))
    }
    @Test fun errorsOnGreenCardsReducePreviewBalanceOnlyOnce() {
        val scheduler = CardScheduler()
        val now = 100L
        val green = ScheduledCard(1,CardStatus.REVIEW_WAITING,nextReviewAt=200,reviewIntervalMillis=100)
        val alreadyYellow = ScheduledCard(2,CardStatus.LEARNING)
        val other = green.copy(cardId=3)
        val before = listOf(green,alreadyYellow,other).associateBy { it.cardId }
        val after = listOf(scheduler.answerPhraseMatching(green,false,now),
            scheduler.answer(alreadyYellow,false,now),scheduler.answerPhraseMatching(other,true,now)).associateBy { it.cardId }
        val progress = DailyWordProgress(expired=setOf(4))
        val updated = progress.withReviewReturns(before,after,now)
        assertEquals(setOf(1L,4L),updated.expired)
        assertEquals(-2,updated.balance)
        assertEquals(updated,updated.withReviewReturns(before,after,now))
    }
    @Test fun dictionaryPreviewMovesOnlyItsOwnCardBetweenGreenAndYellow() {
        val before=mapOf(1L to ScheduledCard(1,CardStatus.LEARNING),
            2L to ScheduledCard(2,CardStatus.REVIEW_WAITING,nextReviewAt=200),
            3L to ScheduledCard(3,CardStatus.LEARNING))
        val after=mapOf(1L to before.getValue(1).copy(status=CardStatus.REVIEW_WAITING,nextReviewAt=300),
            3L to before.getValue(3).copy(status=CardStatus.REVIEW_WAITING,nextReviewAt=300))
        assertEquals(HeaderWordCounts(2,0,1,3),HeaderWordCounts(1,1,1,3).withChanges(before,after,setOf(1,2),100))
        assertEquals(HeaderWordCounts(0,2,1,3),HeaderWordCounts(1,1,1,3).withChanges(before,
            mapOf(2L to before.getValue(2).copy(status=CardStatus.LEARNING)),setOf(1,2),100))
    }
    @Test fun expiredWordsAreYellowAndUntouchedNewWordsAreNotLearning() {
        assertEquals(0,headerWordGroup(ScheduledCard(1,CardStatus.REVIEW_WAITING,nextReviewAt=101),100))
        assertEquals(1,headerWordGroup(ScheduledCard(1,CardStatus.REVIEW_WAITING,nextReviewAt=100),100))
        assertEquals(1,headerWordGroup(ScheduledCard(1,CardStatus.LEARNING),100))
        assertEquals(2,headerWordGroup(ScheduledCard(1),100))
        assertEquals(0,headerWordGroup(ScheduledCard(1,CardStatus.MASTERED),100))
    }

    @Test fun periodTotalsDeduplicateFirstLearningAndReviewWithoutDroppingLoss() {
        val progress = DailyWordProgress(setOf(1,2),setOf(2,3),setOf(2,3,4,5))
        assertEquals(3,progress.completedCount)
        assertEquals(4,progress.lossCount)
        assertEquals(-1,progress.netGrowth)
        assertEquals(-3,progress.balance)
        assertEquals(progress.netGrowth,progress.balance+progress.newCount)
    }
}
