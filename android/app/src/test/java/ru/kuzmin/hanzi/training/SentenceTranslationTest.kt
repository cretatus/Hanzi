package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SentenceTranslationTest {
    @Test fun noPreviousSuccessIsAvailableButTheFullDayIsRequiredAfterSuccess() {
        val success = 100_000L
        assertTrue(translationRepeatAvailable(0, success))
        assertFalse(translationRepeatAvailable(success, success))
        assertFalse(translationRepeatAvailable(success, success + TRANSLATION_REPEAT_DELAY_MILLIS - 1))
        assertTrue(translationRepeatAvailable(success, success + TRANSLATION_REPEAT_DELAY_MILLIS))
        assertTrue(translationRepeatAvailable(success, success + TRANSLATION_REPEAT_DELAY_MILLIS + 1))
        assertFalse(translationRepeatAvailable(success, success - 1))
    }
    @Test fun normalizationKeepsHyphenatedWordsAndDropsCaseAndPunctuation() {
        assertEquals(listOf("кто-то", "сказал", "привет", "ещё", "2", "раза"),
            translationWords("Кто-то сказал: «Привет!» Ещё 2 раза."))
    }
    @Test fun limitsAndOneStepProgressDoNotUseTheChineseAssemblyStreak() {
        assertEquals(5, translationDistractorLimit(6))
        assertEquals(7, translationDistractorLimit(14))
        assertEquals(10, translationDistractorLimit(21))
        assertEquals(1, translationLevelAfterAnswer(0, 6, true))
        assertEquals(4, translationLevelAfterAnswer(5, 6, false))
        assertEquals(0, translationLevelAfterAnswer(0, 6, false))
        assertEquals(5, translationLevelAfterAnswer(5, 6, true))
    }
    @Test fun initialTaskHasNoDistractorsAndDoesNotLoadTheCommonPool() {
        val task = makeTranslationTask("Я читаю книгу.", 0, listOf("другой текст"),
            { error("No fallback needed") }, Random(1))
        assertEquals(3, task.tokens.size)
        assertTrue(task.isFullAssembly)
        assertEquals("[_] [_] [_]", task.template(emptyList()))
    }
    @Test fun localDonorsHavePriorityAndCommonDonorsFillTheShortage() {
        val task = makeTranslationTask("Я читаю книгу", 4, listOf("Я люблю чай", "чай люблю"),
            { listOf("Он пьёт воду.") }, Random(2))
        val extras = task.tokens.map { it.substringAfter('|') }.filter { it !in task.words }
        assertEquals(4, extras.size)
        assertTrue(extras.containsAll(listOf("люблю", "чай")))
        assertEquals(4, extras.distinct().size)
        assertTrue(extras.none { it in task.words })
    }
    @Test fun repeatedWordsAreInterchangeableButWordOrderAndBoundariesAreExact() {
        val task = makeTranslationTask("Я знаю я могу", 0, emptyList(), { emptyList() }, Random(3))
        val answer = listOf("2|я", "1|знаю", "0|я", "3|могу")
        assertTrue(translationAnswerIsCorrect(task, answer))
        assertFalse(translationAnswerIsCorrect(task, answer.reversed()))
        assertFalse(translationAnswerIsCorrect(task, listOf("0|я", "1|знаю", "0|я", "3|могу")))
        assertEquals("я знаю я могу", task.template(answer))
    }
    @Test fun scarceDonorsDoNotCreateDuplicatesOrInventWords() {
        val task = makeTranslationTask("я читаю", 5, listOf("я читаю"), { listOf("я читаю чай") }, Random(4))
        assertEquals(listOf("чай"), task.tokens.map { it.substringAfter('|') }.filter { it !in task.words })
    }
}
