package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType

class DeferredDrillQueueTest {
    @Test fun ordinaryMatchingErrorsWaitForTwoAnswersAndDoNotEnterPhraseSeries() {
        assertEquals(false, shouldStartMatchingDrill(false, true))
        assertEquals(false, shouldStartMatchingDrill(true, false))
        assertEquals(true, shouldStartMatchingDrill(true, true))
        val queue = DeferredDrillQueue().recordOrdinaryMatchingFailure(1).recordOrdinaryMatchingFailure(2)
            .recordOrdinaryMatchingFailure(1)
        assertEquals(listOf(OrdinaryMatchingRetry(1), OrdinaryMatchingRetry(2)), queue.ordinary)
        assertEquals(emptyList<Long>(), queue.beginSeries(emptyList()).seriesIds)
        val once = queue.afterOrdinaryAnswer(3, ExerciseType.HANZI_TO_TRANSLATION, true)
        assertEquals(listOf(1,1), once.ordinary.map { it.remainingAnswers })
        val ready = once.afterOrdinaryAnswer(4, ExerciseType.HANZI_TO_PINYIN, true)
        assertEquals(listOf(0,0), ready.ordinary.map { it.remainingAnswers })
        val failed = ready.afterOrdinaryAnswer(1, ExerciseType.HANZI_TO_TRANSLATION, false)
        assertEquals(listOf(OrdinaryMatchingRetry(2,0), OrdinaryMatchingRetry(1,2)), failed.ordinary)
        val done = failed.afterOrdinaryAnswer(2, ExerciseType.HANZI_TO_TRANSLATION, true)
        assertEquals(listOf(OrdinaryMatchingRetry(1,1)), done.ordinary)
        assertEquals(emptyList<OrdinaryMatchingRetry>(), done.afterOrdinaryAnswer(3, ExerciseType.HANZI_TO_PINYIN, true, setOf(1)).ordinary)
    }

    @Test fun retryTemporarilyEnlargesStackWithoutDisplacingOtherCards() {
        val a = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 3)
        val b = ScheduledCard(2, CardStatus.LEARNING, cycleCorrect = 2)
        val failed = ScheduledCard(3, CardStatus.LEARNING, cycleCorrect = 0)
        val stack = listOf(a,b)
        assertEquals(stack, prioritizeMatchingRetryStack(stack, stack + failed, listOf(OrdinaryMatchingRetry(3,1)), 2))
        assertEquals(listOf(a,b,failed), prioritizeMatchingRetryStack(stack, stack + failed, listOf(OrdinaryMatchingRetry(3,0)), 2))
        assertEquals(2, b.cycleCorrect)
        assertEquals(listOf(failed), prioritizeMatchingRetryStack(emptyList(), listOf(failed), listOf(OrdinaryMatchingRetry(3)), 2))
    }

    @Test fun failuresAreUniquePerCardAndExerciseAndExtendNextSeries() {
        val first = DeferredDrillItem(1, ExerciseType.HANZI_TO_TRANSLATION)
        val tones = DeferredDrillItem(1, ExerciseType.HANZI_TO_TONES)
        val regular = DeferredDrillItem(2, ExerciseType.PINYIN_TO_HANZI)
        val queue = DeferredDrillQueue().recordFailure(first).recordFailure(first).recordFailure(tones)
        val (series, remaining) = queue.startSeries(listOf(regular))
        assertEquals(listOf(first, tones, regular), series)
        assertEquals(emptyList<DeferredDrillItem>(), remaining.pending)
        assertEquals(listOf(first, tones), remaining.active)
    }

    @Test fun laterFailureDoesNotRepeatInTheSameSeries() {
        val item = DeferredDrillItem(1, ExerciseType.WRITE_HANZI)
        val (series, current) = DeferredDrillQueue(listOf(item)).startSeries(emptyList())
        assertEquals(listOf(item), series)
        val next = current.recordFailure(item)
        assertEquals(listOf(item), next.startSeries(emptyList()).first)
        assertEquals(emptyList<DeferredDrillItem>(), next.recordSuccess(item).pending)
    }

    @Test fun failedActiveRepeatMovesToNextSeriesAndOtherRepeatsStayActive() {
        val first = DeferredDrillItem(1, ExerciseType.HANZI_TO_TRANSLATION)
        val second = DeferredDrillItem(2, ExerciseType.WRITE_HANZI)
        val started = DeferredDrillQueue(listOf(first, second)).beginRepeats()
        val afterFailure = started.finishRepeat(first, correct = false)
        assertEquals(listOf(second), afterFailure.active)
        assertEquals(listOf(first), afterFailure.pending)
        val completed = afterFailure.finishRepeat(second, correct = true)
        assertEquals(listOf(first), completed.beginRepeats().active)
    }

    @Test fun seriesKeepsItsUnansweredExercisesAndDefersNewFailures() {
        val matching = DeferredDrillItem(1, ExerciseType.HANZI_TO_TRANSLATION)
        val writing = DeferredDrillItem(1, ExerciseType.WRITE_HANZI)
        val started = DeferredDrillQueue().recordFailure(matching).recordFailure(writing).beginSeries(listOf(2L))
        assertEquals(listOf(1L, 1L, 2L), started.seriesIds)
        assertEquals(3,started.seriesTotal)
        val failed = started.finishSeriesAnswer(1, matching.exerciseType, false)
        assertEquals(listOf(1L, 2L), failed.seriesIds)
        assertEquals(3,failed.seriesTotal)
        assertEquals(listOf(matching), failed.pending)
        val completed = failed.finishSeriesAnswer(1, writing.exerciseType, true)
            .finishSeriesAnswer(2, ExerciseType.HANZI_TO_TONES, false)
        assertEquals(emptyList<Long>(), completed.seriesIds)
        val next = completed.endSeries().beginSeries(emptyList())
        assertEquals(listOf(matching, DeferredDrillItem(2, ExerciseType.HANZI_TO_TONES)), next.active)
        assertEquals(next.active, completed.beginSeries(emptyList()).active)
    }

    @Test fun stoppingSeriesReturnsUnansweredRepeatsToPending() {
        val first = DeferredDrillItem(1, ExerciseType.HANZI_TO_TRANSLATION)
        val second = DeferredDrillItem(2, ExerciseType.WRITE_HANZI)
        val stopped = DeferredDrillQueue(listOf(first, second)).beginSeries(listOf(3)).endSeries()
        assertEquals(listOf(first, second), stopped.pending)
        assertEquals(null, stopped.seriesIds)
        assertEquals(null,stopped.seriesTotal)
    }
}
