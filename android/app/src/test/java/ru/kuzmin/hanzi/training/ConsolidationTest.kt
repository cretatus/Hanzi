package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ConsolidationTest {
    private val config = SchedulerConfig(initialIntervalMillis=1000,minIntervalMillis=1000,masteredIntervalMillis=8000)
    private val scheduler = CardScheduler(config)
    private fun finish(card: ScheduledCard, now: Long): ScheduledCard {
        var state=card
        repeat(5) { if(state.status==CardStatus.LEARNING) state=scheduler.answer(state,true,now) }
        return state
    }

    @Test fun threeCleanCyclesStartCompulsoryPairAndHoldTheInterval() {
        var state=ScheduledCard(1,practicePending=true,writingComplete=false)
        repeat(3) { state=finish(scheduler.beginCycle(state),10_000L+it) }
        assertEquals(3,state.cleanCycles);assertEquals(4000L,state.reviewIntervalMillis)
        state=scheduler.beginCycle(state)
        repeat(5) { state=scheduler.answer(state,true,20_000) }
        assertEquals(CardStatus.LEARNING,state.status);assertEquals(1,state.consolidationStep)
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
        assertEquals(4000L,done.reviewIntervalMillis);assertEquals(0,done.cleanCycles)
        assertEquals(0,scheduler.beginCycle(done).consolidationStep)
    }

    @Test fun infinityRequiresActualWritingCompletion() {
        val state=ScheduledCard(1,CardStatus.LEARNING,repeatLevel=5,cycleCorrect=4,reviewIntervalMillis=8000,
            writingComplete=false)
        assertEquals(CardStatus.REVIEW_WAITING,scheduler.answer(state,true,20_000).status)
        assertEquals(CardStatus.MASTERED,scheduler.answer(state.copy(writingComplete=true),true,20_000).status)
    }

    @Test fun fullPracticeDoesNotIntroduceAnUnnecessaryCompulsoryPair() {
        val state=ScheduledCard(1,CardStatus.REVIEW_WAITING,cleanCycles=4,practicePending=false)
        assertEquals(0,scheduler.beginCycle(state).consolidationStep)
    }
}
