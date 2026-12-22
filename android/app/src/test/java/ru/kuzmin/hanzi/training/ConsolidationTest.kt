package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ConsolidationTest {
    @Test fun incidentalSuccessGraduatesWithoutCompletingThePracticeStage() {
        val scheduler = CardScheduler(SchedulerConfig())
        val state = ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=4,cleanCycles=3,
            consolidationStep=2,practicePending=true,reviewIntervalMillis=4000)
        val done=scheduler.answerPhraseMatching(state,true,20_000)
        assertEquals(0,done.cycleCorrect)
        assertEquals(0,done.consolidationStep)
        assertEquals(CardStatus.REVIEW_WAITING,done.status)
        assertEquals(4000L,done.reviewIntervalMillis)
        assertEquals(1,done.totalCorrect)
    }
    private val config = SchedulerConfig(initialIntervalMillis=1000,minIntervalMillis=1000,maxReviewIntervalMillis=8000)
    private val scheduler = CardScheduler(config)
    private fun finish(card: ScheduledCard, now: Long): ScheduledCard {
        var state=card
        repeat(5) { if(state.status==CardStatus.LEARNING) state=scheduler.answer(state,true,now) }
        return state
    }

    @Test fun threeCyclesStartPracticeAndTwoAnswersHoldTheIntervalWithoutHoldingTheStatus() {
        var state=ScheduledCard(1,practicePending=true,writingComplete=false)
        repeat(3) { state=finish(scheduler.beginCycle(state),10_000L+it) }
        assertEquals(3,state.cleanCycles);assertEquals(4000L,state.reviewIntervalMillis)
        state=scheduler.beginCycle(state)
        state=scheduler.answerConsolidation(state,true,20_000,false)
        assertEquals(2,state.consolidationStep);assertEquals(CardStatus.LEARNING,state.status)
        state=scheduler.answerConsolidation(state,true,20_000,true)
        assertEquals(CardStatus.REVIEW_WAITING,state.status)
        assertEquals(4000L,state.reviewIntervalMillis);assertEquals(4,state.cleanCycles)
    }

    @Test fun completingAllPracticeResumesDoubling() {
        val state=ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=4,repeatLevel=3,reviewIntervalMillis=4000,
            cleanCycles=4,consolidationStep=2,practicePending=false,writingComplete=true)
        val done=scheduler.answerConsolidation(state,true,20_000,true)
        assertEquals(8000L,done.reviewIntervalMillis)
        assertEquals(CardStatus.REVIEW_WAITING,done.status)
    }

    @Test fun anErrorExitsConsolidationAndRestartsNormalLearning() {
        val state=ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=4,repeatLevel=3,reviewIntervalMillis=8000,
            cleanCycles=4,consolidationStep=2,practicePending=true,writingComplete=false)
        val error=scheduler.answer(state,false,20_000)
        assertEquals(0,error.cleanCycles);assertEquals(0,error.consolidationStep);assertEquals(0,error.cycleCorrect)
        val done=finish(error,20_000)
        assertEquals(1000L,done.reviewIntervalMillis);assertEquals(1,done.cleanCycles)
        assertEquals(0,scheduler.beginCycle(done).consolidationStep)
    }

    @Test fun incompleteWritingCannotPreventALearnedStatusAndEveryStatusHasATimer() {
        val state=ScheduledCard(1,CardStatus.LEARNING,repeatLevel=5,cycleCorrect=4,reviewIntervalMillis=8000,
            writingComplete=false)
        assertEquals(CardStatus.REVIEW_WAITING,scheduler.answer(state,true,20_000).status)
        val done=scheduler.answer(state.copy(writingComplete=true),true,20_000)
        assertEquals(CardStatus.REVIEW_WAITING,done.status)
        assertEquals(8000L,done.reviewIntervalMillis)
        assertEquals(28000L,done.nextReviewAt)
    }

    @Test fun fullPracticeDoesNotIntroduceAnUnnecessaryCompulsoryPair() {
        val state=ScheduledCard(1,CardStatus.REVIEW_WAITING,cleanCycles=4,practicePending=false)
        assertEquals(0,scheduler.beginCycle(state).consolidationStep)
    }

    @Test fun newRequirementsHoldTheCurrentLargerIntervalUntilMasteryIsComplete() {
        val active=ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=4,cleanCycles=5,reviewIntervalMillis=6000,
            practicePending=true)
        assertEquals(6000L,scheduler.answer(active,true,100).reviewIntervalMillis)
        assertEquals(8000L,scheduler.answer(active.copy(practicePending=false),true,100).reviewIntervalMillis)
    }

    @Test fun anErrorRestartsTheOneTwoFourSequenceRegardlessOfLifetimeSuccesses() {
        var state=scheduler.answer(ScheduledCard(1,CardStatus.LEARNING,cleanCycles=9,reviewIntervalMillis=8000,
            successfulReviewCycles=20,practicePending=true),false,100)
        for(expected in listOf(1000L,2000L,4000L,4000L)) {
            state=finish(state,100)
            assertEquals(expected,state.reviewIntervalMillis)
            state=scheduler.beginCycle(state)
        }
    }
}
