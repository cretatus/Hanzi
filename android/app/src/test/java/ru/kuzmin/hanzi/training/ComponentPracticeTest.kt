package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ComponentPracticeTest {
    private val task = SentenceOrderTask(listOf("走", "取"), setOf(0, 1),
        listOf("x0|木", "1|取", "x1|日", "x2|月", "0|走", "x3|水", "x4|火", "x5|土",
            "x6|金", "x7|口", "x8|心", "x9|手"), "⿺走取")

    @Test fun firstErrorRevealsOnlyTheTargetOccurrenceWithoutChangingTheTask() {
        assertEquals("感兴＿", componentWordPrompt("感兴趣", "趣", false))
        assertEquals("感兴趣", componentWordPrompt("感兴趣", "趣", true))
        assertEquals("＿明", componentWordPrompt("明明", "明", false))
        assertEquals(task, componentPracticeTask(task, 0))
        assertEquals(task, componentPracticeTask(task, 1))
    }

    @Test fun secondErrorRemovesHalfOfTheDistractorsAndPreservesAllAnswerButtons() {
        val helped = componentPracticeTask(task, 2)
        assertEquals(5, helped.tokens.count { it.startsWith("x") })
        assertEquals(task.missingIndices, helped.missingIndices)
        assertTrue(helped.tokens.containsAll(listOf("0|走", "1|取")))
        assertEquals(task.tokens.filter { it in helped.tokens }, helped.tokens)
        assertTrue(helped.isCorrect(listOf("0|走", "1|取")))
    }

    @Test fun thirdErrorFixesFirstComponentAndAgainHalvesTheRemainingDistractors() {
        val helped = componentPracticeTask(task, 3)
        assertEquals(setOf(1), helped.missingIndices)
        assertEquals(2, helped.tokens.count { it.startsWith("x") })
        assertFalse("The filled component cannot be picked a second time", "0|走" in helped.tokens)
        assertFalse(SentenceSlots().isComplete(helped))
        val answer = SentenceSlots().insert("1|取", helped)
        assertTrue(answer.isComplete(helped))
        assertTrue(helped.isCorrect(answer.chosen))
        assertEquals(listOf("0|走", "1|取"), helped.completedTokens(answer.chosen))
        assertEquals(answer, answer.select(0, helped))
        assertEquals(helped, componentPracticeTask(task, 20))
    }

    @Test fun repeatedComponentsKeepSeparateButtonsAndTheAssistedAnswerRemainsSolvable() {
        val repeated = SentenceOrderTask(listOf("木", "木", "木"), setOf(0, 1, 2),
            listOf("2|木", "x0|日", "0|木", "1|木"), "⿱木⿰木木")
        val helped = componentPracticeTask(repeated, 3)
        assertEquals(listOf("2|木", "1|木"), helped.tokens)
        assertTrue(helped.isCorrect(helped.tokens))
        assertEquals(2, helped.answerSize)
    }
}
