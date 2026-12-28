package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*

class ExerciseDebtsTest {
    private val config = SchedulerConfig(correctAnswersPerCycle=5)
    private val scheduler = CardScheduler(config)
    private val active = ScheduledCard(1, CardStatus.LEARNING)
    private fun answer(card: ScheduledCard, type: ru.kuzmin.hanzi.data.ExerciseType, correct: Boolean = true) =
        scheduler.answer(scheduler.prepareExerciseAnswer(card,type,correct),correct,1000)

    @Test fun fifoDeduplicatesAndPrioritizesOnlyAtConfiguredThreshold() {
        var card = answer(active,HANZI_TO_TONES,false)
        card = answer(card,PINYIN_TO_HANZI,false)
        card = answer(card,HANZI_TO_TONES,false)
        assertEquals(listOf(HANZI_TO_TONES,PINYIN_TO_HANZI),card.exerciseDebts)
        assertEquals("0 (2)",card.cycleCounterLabel(card.cycleCorrect))
        card = answer(card,HANZI_TO_TRANSLATION)
        assertEquals(2,card.exerciseDebts.size)
        assertNull(card.readyExerciseDebt(config))
        repeat(3) { card = answer(card,HANZI_TO_TRANSLATION) }
        assertEquals("4 (2)",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(HANZI_TO_TONES,card.readyExerciseDebt(config))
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

    @Test fun successDuringNaturalRotationClosesAnyMatchingDebtBeforeThreshold() {
        var card = active.copy(cycleCorrect=1).withExerciseFailure(HANZI_TO_TONES)
            .withExerciseFailure(PINYIN_TO_HANZI).withExerciseFailure(WRITE_HANZI)
        assertNull(card.readyExerciseDebt(config))
        card = answer(card,PINYIN_TO_HANZI)
        assertEquals(2,card.cycleCorrect)
        assertEquals(listOf(HANZI_TO_TONES,WRITE_HANZI),card.exerciseDebts)
        card = answer(card,HANZI_TO_TONES)
        assertEquals("3 (1)",card.cycleCounterLabel(card.cycleCorrect))
        assertNull(card.readyExerciseDebt(config))
        card = answer(card,WRITE_HANZI)
        assertEquals("4",card.cycleCounterLabel(card.cycleCorrect))
        assertEquals(CardStatus.LEARNING,card.status)
        assertEquals(CardStatus.REVIEW_WAITING,answer(card,HANZI_TO_TRANSLATION).status)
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
