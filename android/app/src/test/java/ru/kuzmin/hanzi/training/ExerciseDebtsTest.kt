package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*

class ExerciseDebtsTest {
    @Test fun postMatchLimitCountsOnlyAvailableDebtsInRequestedOrder() {
        val states = (1L..7L).associateWith { id ->
            ScheduledCard(id, CardStatus.LEARNING, exerciseDebts = listOf(HANZI_TO_TRANSLATION),
                difficultUntil = if (id == 2L) 12_000 else 0)
        }
        val waiting = DebtScenario(1, HANZI_TO_TRANSLATION, DebtStage.REPAIR, failedAt = 9_001)
        val ready = DebtScenario(5, HANZI_TO_TRANSLATION, DebtStage.REPAIR, failedAt = 9_000)
        val actual = postMatchDebtCardIds(listOf(1, 2, 3, 5, 5, 4, 7, 6), states, listOf(waiting, ready),
            now = 10_000, delayMillis = 1_000) { id, _ -> id != 3L }

        assertEquals(listOf(5L, 4L, 7L), actual)
    }
    @Test fun listeningIsNeverSelectedWithoutEnabledAvailableSound() {
        assertFalse(useSequentialListening(false,true,true))
        assertFalse(useSequentialListening(true,false,true))
        assertFalse(useSequentialListening(true,true,false))
        assertTrue(useSequentialListening(true,true,true))
    }
    @Test fun errorCanQueueImmediateGuidanceAndDisabledSettingSkipsIt() {
        val card = ScheduledCard(42,CardStatus.LEARNING,exerciseDebts=listOf(ExerciseType.HANZI_TO_TONES))
        val guided = DebtScenarios().sync(card,failed=true,guidedAfterError=true)
        assertEquals(DebtStage.GUIDED,guided.entries.single().stage)
        assertEquals(DebtStage.REPAIR,guided.guided(42,listOf(42),immediateRepair=true).entries.single().stage)
        assertEquals(DebtStage.REPAIR,DebtScenarios().sync(card,failed=true,guidedAfterError=false).entries.single().stage)
    }
    @Test fun forgettingOneDebtResetsProgressButKeepsOtherDebtsAndInterval() {
        val before = ScheduledCard(42,CardStatus.LEARNING,cycleCorrect=6,globalCorrectStreak=6,
            reviewIntervalMillis=12345,exerciseDebts=listOf(ExerciseType.HANZI_TO_TONES,ExerciseType.SENTENCE_ORDER))
        val after = before.forgetExerciseDebt(ExerciseType.HANZI_TO_TONES)
        assertEquals(0,after.cycleCorrect)
        assertEquals(0,after.globalCorrectStreak)
        assertEquals(12345L,after.reviewIntervalMillis)
        assertEquals(listOf(ExerciseType.SENTENCE_ORDER),after.exerciseDebts)
        assertEquals(after,after.forgetExerciseDebt(ExerciseType.HANZI_TO_TONES))
    }
    private val config = SchedulerConfig(correctAnswersPerCycle=5)
    private val scheduler = CardScheduler(config)
    private val active = ScheduledCard(1, CardStatus.LEARNING)
    private fun answer(card: ScheduledCard, type: ru.kuzmin.hanzi.data.ExerciseType, correct: Boolean = true) =
        scheduler.answer(scheduler.prepareExerciseAnswer(card,type,correct),correct,1000)

    @Test fun fifoDeduplicatesAndPrioritizesOnlyAtConfiguredThreshold() {
        var card = answer(active,HANZI_TO_TONES,false)
        card = answer(card,PINYIN_TO_HANZI,false)
        card = answer(card,HANZI_TO_TONES,false)
        assertEquals(listOf(PINYIN_TO_HANZI,HANZI_TO_TONES),card.exerciseDebts)
        assertEquals("0 (2)",card.cycleCounterLabel(card.cycleCorrect))
        card = answer(card,HANZI_TO_TRANSLATION)
        assertEquals(2,card.exerciseDebts.size)
        assertNull(card.readyExerciseDebt(config))
        repeat(2) { card = answer(card,HANZI_TO_TRANSLATION) }
        assertEquals("3 (2)",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(PINYIN_TO_HANZI,card.readyExerciseDebt(config))
        card = answer(card,HANZI_TO_TRANSLATION)
        assertEquals("4 (2)",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(PINYIN_TO_HANZI,card.readyExerciseDebt(config))
        card = answer(card,TRANSLATION_TO_HANZI)
        assertEquals(2,card.exerciseDebts.size)
        card = answer(card,HANZI_TO_TONES)
        assertEquals("6 (1)",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(CardStatus.LEARNING,card.status)
        assertEquals(0L,card.nextReviewAt)
        card = answer(card,PINYIN_TO_HANZI)
        assertEquals(CardStatus.REVIEW_WAITING,card.status)
        assertTrue(card.exerciseDebts.isEmpty())
    }

    @Test fun scenarioRequiresBothSpacedSuccessesAndGuidedPractice() {
        val ids = listOf(1L, 2L)
        val error = active.withExerciseFailure(HANZI_TO_TONES)
        var q = DebtScenarios().sync(error,true)
        assertEquals(DebtStage.CARD_SUCCESS,q.success(2,ids).head(ids)?.stage)
        q=q.success(1,ids)
        assertEquals(DebtStage.OTHER_BEFORE_GUIDED,q.success(1,ids).head(ids)?.stage)
        q=q.success(2,ids)
        assertEquals(DebtStage.GUIDED,q.head(ids)?.stage)
        q=q.guided(1,ids)
        assertEquals(DebtStage.OTHER_AFTER_GUIDED,q.success(1,ids).head(ids)?.stage)
        q=q.success(2,ids)
        assertEquals(DebtStage.REPAIR,q.head(ids)?.stage)
        assertNull(q.sync(error.copy(exerciseDebts=emptyList()),false).head(ids))
    }

    @Test fun groupSuccessAdvancesExactlyOneMilestoneAndChainUsesIndividualDebt() {
        val ids = listOf(1L,2L)
        val card = active.withExerciseFailure(SENTENCE_STEPS)
        assertEquals(listOf(HANZI_TO_TRANSLATION),card.exerciseDebts)
        val q = DebtScenarios().sync(card,true)
        val one = q.success(setOf(1L,2L),ids)
        assertEquals(DebtStage.OTHER_BEFORE_GUIDED,one.head(ids)?.stage)
        assertEquals(DebtStage.GUIDED,one.success(setOf(1L,2L),ids).head(ids)?.stage)
        assertEquals(HANZI_TO_TONE_GRID,guidedPracticePreference(HANZI_TO_TONES).first())
        assertEquals(WRITE_HANZI,guidedPracticePreference(WRITE_HANZI).first())
    }

    @Test fun repeatedFailureMovesToEndAndResetsScenario() {
        val ids = listOf(1L,2L)
        val first = active.withExerciseFailure(HANZI_TO_TONES)
        val second = active.copy(cardId=2).withExerciseFailure(WRITE_HANZI)
        val q = DebtScenarios().sync(first,true).success(1,ids).sync(second,true).sync(first,true)
        assertEquals(listOf(2L,1L),q.entries.map { it.cardId })
        assertEquals(DebtStage.CARD_SUCCESS,q.entries.last().stage)
        assertEquals(1,q.sync(first.copy(difficultUntil=100),false).entries.size)
    }

    @Test fun successDuringNaturalRotationClosesAnyMatchingDebtBeforeThreshold() {
        var card = active.copy(cycleCorrect=1).withExerciseFailure(HANZI_TO_TONES)
            .withExerciseFailure(PINYIN_TO_HANZI).withExerciseFailure(WRITE_HANZI)
        assertNull(card.readyExerciseDebt(config))
        card = answer(card,PINYIN_TO_HANZI)
        assertEquals(2,card.cycleCorrect)
        assertEquals(listOf(HANZI_TO_TONES,WRITE_HANZI),card.exerciseDebts)
        card = answer(card,HANZI_TO_TONES)
        assertEquals("3 (1)",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(WRITE_HANZI,card.readyExerciseDebt(config))
        card = answer(card,WRITE_HANZI)
        assertEquals("4",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(CardStatus.LEARNING,card.status)
        assertEquals(CardStatus.REVIEW_WAITING,answer(card,HANZI_TO_TRANSLATION).status)
    }

    @Test fun priorityWaitsForAnUnrelatedExerciseAndIsGrantedOnlyOnce() {
        val queue = DebtPriorityQueue(5)
        val before = active.copy(cycleCorrect=4,exerciseDebts=listOf(HANZI_TO_TONES,PINYIN_TO_HANZI))
        val atLimit = before.copy(cycleCorrect=5)
        queue.earned(before,atLimit,group=false)
        assertEquals(listOf(2L,1L),queue.order(listOf(1L,2L),mapOf(1L to atLimit)))
        queue.finished(setOf(1L,2L))
        assertEquals(listOf(2L,1L),queue.order(listOf(1L,2L),mapOf(1L to atLimit)))
        queue.finished(setOf(2L))
        assertEquals(listOf(1L,2L),queue.order(listOf(2L,1L),mapOf(1L to atLimit)))
        queue.shown(1,HANZI_TO_TONES,atLimit)
        val remaining = atLimit.copy(cycleCorrect=6,exerciseDebts=listOf(PINYIN_TO_HANZI))
        queue.earned(atLimit,remaining,group=false)
        assertEquals(listOf(2L,1L),queue.order(listOf(2L,1L),mapOf(1L to remaining)))
        val afterGroup=remaining.copy(cycleCorrect=7)
        queue.earned(remaining,afterGroup,group=true)
        queue.finished(setOf(2L))
        assertEquals(listOf(1L,2L),queue.order(listOf(2L,1L),mapOf(1L to afterGroup)))
    }

    @Test fun groupSuccessCannotCloseMatchingDebtOrGraduate() {
        val card = active.copy(cycleCorrect=4).withExerciseFailure(WORD_MATCH).withExerciseFailure(WORD_PINYIN_MATCH)
        assertEquals(listOf(HANZI_TO_TRANSLATION,HANZI_TO_PINYIN),card.exerciseDebts)
        val grouped = answer(card,WORD_MATCH)
        assertEquals(5,grouped.cycleCorrect)
        assertEquals(card.exerciseDebts,grouped.exerciseDebts)
        val first = answer(grouped,HANZI_TO_TRANSLATION)
        assertEquals(6,first.cycleCorrect)
        assertEquals(CardStatus.LEARNING,first.status)
        assertEquals(CardStatus.REVIEW_WAITING,answer(first,HANZI_TO_PINYIN).status)
    }

    @Test fun chainDebtCanBeClosedAfterItsScoredWordsWithoutDoubleCredit() {
        val card = active.copy(cycleCorrect=4).withExerciseFailure(SENTENCE_WRITING)
        val scored = scheduler.answer(scheduler.prepareExerciseAnswer(card,SENTENCE_WRITING,true,closeDebt=false),true,1000)
        assertEquals(5,scored.cycleCorrect)
        assertEquals(CardStatus.LEARNING,scored.status)
        val closed = scheduler.completeExerciseDebt(scored,SENTENCE_WRITING,2000)
        assertEquals(CardStatus.REVIEW_WAITING,closed.status)
        assertEquals(scored.totalCorrect,closed.totalCorrect)
        assertEquals(scored.totalPresentations,closed.totalPresentations)
    }

    @Test fun persistenceKeepsOrderAndCustomThreshold() {
        val debts = listOf(TRANSLATION_TO_HANZI,WRITE_HANZI,SENTENCE_ORDER)
        assertEquals(debts,decodeExerciseDebts(encodeExerciseDebts(debts+WRITE_HANZI)))
        assertEquals(emptyList<ru.kuzmin.hanzi.data.ExerciseType>(),decodeExerciseDebts(""))
        val card=active.copy(cycleCorrect=2,exerciseDebts=debts)
        assertNull(card.readyExerciseDebt(config))
        assertEquals(TRANSLATION_TO_HANZI,card.readyExerciseDebt(SchedulerConfig(correctAnswersPerCycle=3)))
    }
}
