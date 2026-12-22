package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType

class DeferredDrillQueueTest {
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
