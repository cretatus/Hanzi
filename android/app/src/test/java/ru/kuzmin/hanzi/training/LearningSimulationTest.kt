package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningSimulationTest {
    private val hour = 60L * 60 * 1000

    @Test fun `virtual month serves due reviews and keeps every card in a valid state`() {
        val clock = MutableTrainingClock()
        val simulation = LearningSimulation(
            initialCards = (1L..80L).map(::ScheduledCard),
            scheduler = CardScheduler(
                SchedulerConfig(
                    workingStackSize = 20,
                    studyShare = 0.5,
                    correctAnswersPerCycle = 3,
                    // Keep this historical full-cycle workload as the zero-credit baseline.
                    reviewStartingCorrectAnswers = 0,
                    queueLevels = 4,
                    initialIntervalMillis = 24 * hour,
                    minIntervalMillis = 24 * hour,
                    maxReviewIntervalMillis = 30L * 24 * hour,
                ),
            ),
            clock = clock,
            newCardPriority = (1L..80L).map { it to it.toInt() }.toMap(),
            randomSeed = 42,
        )

        val report = simulation.run(days = 30, answersPerSession = 75)

        assertEquals(60, report.sessions)
        assertTrue("The learner should practise a substantial part of the planned sessions", report.answers > 2_000)
        assertTrue("Due timers must bring cards back to the learner", report.dueReviewsServed > 0)
        assertTrue("The model must make both correct and incorrect answers", report.correctAnswers in 1 until report.answers)
        assertEquals(80, report.statusCounts.values.sum())
        assertTrue("Every configured exercise should be observable in a long run", report.exerciseCounts.keys.containsAll(LearningSimulation.DEFAULT_EXERCISES))
        assertEquals(report.answers, report.events.size)
        assertTrue(report.events.all { it.session in 1..2 && it.day in 0 until 30 })
        assertTrue(report.introductions.isNotEmpty())
        assertTrue(report.cardSummaries.all { it.presentations == it.correctAnswers + it.errors })
        assertTrue(simulation.cardStates().all { it.totalPresentations > 0 })
    }

    @Test fun `virtual clock makes a delayed review available without waiting in real time`() {
        val clock = MutableTrainingClock()
        val scheduler = CardScheduler(
            SchedulerConfig(
                workingStackSize = 1,
                studyShare = 0.0,
                correctAnswersPerCycle = 1,
                initialIntervalMillis = hour,
                minIntervalMillis = hour,
            ),
        )
        val first = scheduler.beginCycle(ScheduledCard(1))
        val waiting = scheduler.answer(first, isCorrect = true, now = clock.nowMillis())
        assertEquals(CardStatus.REVIEW_WAITING, waiting.status)
        assertTrue(scheduler.buildWorkingStack(listOf(waiting), clock.nowMillis()).isEmpty())

        clock.advanceBy(hour)
        val returned = scheduler.buildWorkingStack(listOf(waiting), clock.nowMillis())
        assertEquals(listOf(1L), returned.map { it.cardId })
        assertEquals(CardStatus.LEARNING, returned.single().status)
    }

    @Test fun `one year baseline reports a full HSK one sized learning programme`() {
        val cardIds = 1L..300L
        val simulation = LearningSimulation(
            initialCards = cardIds.map(::ScheduledCard),
            scheduler = CardScheduler(
                SchedulerConfig(
                    workingStackSize = 20,
                    studyShare = 0.5,
                    correctAnswersPerCycle = 5,
                    queueLevels = 5,
                    initialIntervalMillis = 24 * hour,
                    minIntervalMillis = 24 * hour,
                ),
            ),
            clock = MutableTrainingClock(),
            newCardPriority = cardIds.mapIndexed { index, id -> id to index }.toMap(),
            randomSeed = 20260821,
        )

        val report = simulation.run(days = 365, answersPerSession = 90)
        println(
            "HSK-1 baseline: answers=${report.answers}; correct=${report.correctAnswers}; " +
                "errors=${report.errors}; accuracy=${"%.1f".format(report.accuracy * 100)}%; " +
                "dueReviews=${report.dueReviewsServed}; states=${report.statusCounts}; exercises=${report.exerciseCounts}; " +
                "allIntroducedDay=${report.allCardsIntroducedAtMillis?.div(24L * hour)}; " +
                "allFirstCycleCompletedDay=${report.allCardsCompletedInitialCycleAtMillis?.div(24L * hour)}; " +
                "allMasteredDay=${report.allCardsMasteredAtMillis?.div(24L * hour)}",
        )
        val introductionsByDay = report.introductions.groupingBy { it.day }.eachCount()
        val cards = report.cardSummaries
        println(
            "HSK-1 trace: events=${report.events.size}; newIntroductions=${report.introductions.size}; " +
                "newPerActiveDay=${"%.2f".format(introductionsByDay.values.average())}; peakNewDay=${introductionsByDay.values.maxOrNull()}; " +
                "presentationsPerCard=${cards.minOf { it.presentations }}..${cards.maxOf { it.presentations }}; " +
                "exerciseCoveragePerCard=${cards.minOf { it.exerciseTypes.size }}..${cards.maxOf { it.exerciseTypes.size }}; " +
                "maxDueReviewsPerCard=${cards.maxOf { it.dueReviews }}",
        )

        assertEquals(300, report.statusCounts.values.sum())
        assertEquals(300, report.introductions.size)
        assertTrue(report.dueReviewsServed > 0)
        assertTrue(report.statusCounts.getValue(CardStatus.NEW) < 300)
    }

    @Test fun `two year baseline keeps long interval reviews active after initial HSK one completion`() {
        val cardIds = 1L..300L
        val simulation = LearningSimulation(
            initialCards = cardIds.map(::ScheduledCard),
            scheduler = CardScheduler(
                SchedulerConfig(
                    workingStackSize = 20,
                    studyShare = 0.5,
                    correctAnswersPerCycle = 5,
                    queueLevels = 5,
                    initialIntervalMillis = 24 * hour,
                    minIntervalMillis = 24 * hour,
                ),
            ),
            clock = MutableTrainingClock(),
            newCardPriority = cardIds.mapIndexed { index, id -> id to index }.toMap(),
            randomSeed = 20260821,
        )
        val report = simulation.run(days = 730, answersPerSession = 90)
        println("HSK-1 two-year baseline: states=${report.statusCounts}; allMasteredDay=${report.allCardsMasteredAtMillis?.div(24L * hour)}")

        // MASTERED is a legacy import state. Long-term mastery now keeps an annual timer.
        val finalCards = simulation.cardStates()
        assertEquals(0, report.statusCounts.getValue(CardStatus.MASTERED))
        assertTrue(finalCards.any { it.status == CardStatus.REVIEW_WAITING &&
            it.reviewIntervalMillis == ANNUAL_REVIEW_INTERVAL_MILLIS })
        assertTrue(finalCards.all { it.reviewIntervalMillis <= ANNUAL_REVIEW_INTERVAL_MILLIS })
        assertTrue(report.events.any { it.wasDueReview && it.answeredAtMillis >
            checkNotNull(report.allCardsCompletedInitialCycleAtMillis) })
        assertTrue(report.statusCounts.getValue(CardStatus.REVIEW_WAITING) > 0)
        assertEquals(300, report.statusCounts.values.sum())
    }
}
