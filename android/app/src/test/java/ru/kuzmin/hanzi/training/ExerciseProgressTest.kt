package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ExerciseProgressTest {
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
    }
}
