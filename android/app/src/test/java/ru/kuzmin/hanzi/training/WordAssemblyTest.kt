package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class WordAssemblyTest {
    @Test fun distractorsPreferSimilarCharacters() {
        val task = makeWordAssemblyTask("中国", listOf("甲乙丙丁戊己庚辛壬癸", "囗"), Random(4)) { _, candidate ->
            if (candidate == "囗") 100 else 0
        }
        assertTrue(task.tokens.any { it.startsWith("x") && it.endsWith("|囗") })
        assertEquals(10,task.tokens.size-task.answerSize)
    }
    @Test fun assemblesRepeatedCharactersAndLeavesNonChineseFixed() {
        assertFalse(canAssembleWord("好"))
        assertTrue(canAssembleWord("看看"))
        assertTrue(canAssembleWord("𠀀中"))
        assertEquals(2, makeWordAssemblyTask("𠀀中", emptyList(), Random(1)).answerSize)
        val task = makeWordAssemblyTask("看一看", listOf("中国", "我们", "学生"), Random(7))
        assertEquals(3, task.answerSize)
        assertEquals(10, task.tokens.size - task.answerSize)
        assertTrue(task.isCorrect(task.correctTokens))
        assertFalse(task.isCorrect(task.correctTokens.reversed().drop(1)))
        val mixed = makeWordAssemblyTask("中A国", emptyList(), Random(1))
        assertEquals(2, mixed.answerSize)
        assertTrue(mixed.isCorrect(listOf("0|中", "2|国")))
        assertEquals(10, mixed.tokens.size - mixed.answerSize)
    }
}
