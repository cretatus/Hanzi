package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import kotlin.random.Random

class StudyProgramTest {
    @Test fun errorsStayInLocalFifoAndRestartOnlyCurrentRepairWithoutDuplicates() {
        var p = StudyProgram(listOf(1, 2, 3)).rootFailed(listOf(2))
        p = p.success().success().fail(listOf(3, 2, 1))
        assertEquals(listOf(1L, 2L, 3L), p.repairs.map { it.cardId })
        assertEquals(0, p.repairs.first().step)
        p = p.finishRepair().success().finishRepair().finishRepair()
        assertTrue(p.complete) // Repair successes also discharge later roots.
    }
    @Test fun failedPhraseSurvivesRestartButSuccessfulPhrasesDoNotReenterSelection() {
        var p = StudyProgram(listOf(1)).rootFailed(emptyList()).phraseShown(10)
            .phraseFailed(10, listOf(2)).success().fail(listOf(2))
        assertEquals(listOf(10L), p.repairs.first().retryPhrases)
        assertEquals(listOf(10L), p.repairs.first().usedPhrases)
        p = p.phraseSucceeded(10)
        assertTrue(p.repairs.first().retryPhrases.isEmpty())
        assertEquals(listOf(1L, 2L), p.repairs.map { it.cardId })
    }
    @Test fun unrelatedMatchingMistakeKeepsAnchorProgressAndMixesOtherCards() {
        val order=listOf(ExerciseType.HANZI_TO_TRANSLATION,ExerciseType.TRANSLATION_TO_HANZI,ExerciseType.WORD_MATCH)
        var p=StudyProgram(listOf(1),repairs=listOf(RepairItem(1,step=2,order=order))).failCards(listOf(2,3))
        assertEquals(2,p.repairs.first().step)
        assertFalse(p.repairs.first().hadErrors)
        assertEquals(listOf(2L,3L),p.repairs.drop(1).map { it.cardId })
        p=p.copy(repairs=p.repairs.map { if(it.order.isEmpty()) it.copy(order=order) else it })
            .selectNext(ExerciseType.WORD_MATCH,"hanzi",1,Random(2))
        assertNotEquals(1L,p.currentId)
        assertEquals(ExerciseType.HANZI_TO_TRANSLATION,p.repairs.first().order.first())
        assertEquals(0,p.rootIndex)
    }
    @Test fun directionsAlternateAndEveryWritableCharacterGetsItsOwnStage() {
        val history=mapOf(ExerciseType.PINYIN_TO_HANZI.name to 100L,ExerciseType.TRANSLATION_TO_PINYIN.name to 100L)
        val plan=repairPlan(REPAIR_EXERCISES,history,listOf("甲","乙","甲"),Random(1))
        assertTrue(ExerciseType.HANZI_TO_PINYIN in plan.order)
        assertTrue(ExerciseType.PINYIN_TO_TRANSLATION in plan.order)
        assertFalse(ExerciseType.PINYIN_TO_HANZI in plan.order)
        assertEquals(listOf("甲","乙"),plan.writingCharacters)
        assertEquals(listOf(ExerciseType.WRITE_HANZI,ExerciseType.WRITE_HANZI),plan.order.takeLast(2))
        assertEquals(1,plan.order.count { it==ExerciseType.HANZI_TO_TRANSLATION })
    }
    @Test fun fiveAnswerKindsCanBeArrangedWithoutAdjacentRepetitionsAfterFailure() {
        repeat(150) { seed ->
            val random=Random(seed)
            val plan=repairPlan(REPAIR_EXERCISES,emptyMap(),emptyList(),random)
            var p=StudyProgram(listOf(1),repairs=listOf(RepairItem(1,order=plan.order)))
            var kind="pinyin"; var last=ExerciseType.HANZI_TO_TONES
            repeat(5) {
                p=p.selectNext(last,kind,1,random)
                val type=p.repairs.first().order[p.repairs.first().step]
                val remaining=p.repairs.first().order.drop(p.repairs.first().step).takeWhile { repairAnswerKind(it).isNotEmpty() }
                if(remaining.any { repairAnswerKind(it)!=kind }) assertNotEquals("seed=$seed",kind,repairAnswerKind(type))
                kind=repairAnswerKind(type); last=type; p=p.success()
            }
        }
    }
    @Test fun repairTonesChangeMultipleSyllablesAndKeepExactlyFiveDistinctAnswers() {
        repeat(30) { seed ->
            val options=repairToneOptions("gǎnxìngqù",Random(seed))
            assertEquals(5,options.toSet().size)
            assertTrue("gǎnxìngqù" in options)
            assertTrue(options.any { (toneDifferenceCount(it,"gǎnxìngqù") ?: 0)>1 })
        }
        assertEquals(5,repairToneOptions("mǎ",Random(1)).toSet().size)
    }
}
