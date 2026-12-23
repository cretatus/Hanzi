package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SentenceTranslationTest {
    @Test fun onlyRussianTranslationsOfFiveThroughTenWordsAreEligible() {
        assertFalse(translationExerciseAvailable("один два три четыре"))
        assertTrue(translationExerciseAvailable("один два три четыре пять"))
        assertTrue(translationExerciseAvailable("один два три четыре пять шесть семь восемь девять десять"))
        assertFalse(translationExerciseAvailable("один два три четыре пять шесть семь восемь девять десять одиннадцать"))
    }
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
    @Test fun fiveLocalDistractorsAvoidLoadingTheCommonPool() {
        val task = makeTranslationTask("Я читаю книгу.", listOf("другой текст про красивый город"),
            { error("No fallback needed") }, Random(1))
        assertEquals(8, task.tokens.size)
        assertTrue(task.isFullAssembly)
        assertEquals("[_] [_] [_]", task.template(emptyList()))
    }
    @Test fun localDonorsHavePriorityAndCommonDonorsFillTheShortage() {
        val task = makeTranslationTask("Я читаю книгу", listOf("Я люблю чай", "чай люблю"),
            { listOf("Он пьёт воду.") }, Random(2))
        val extras = task.tokens.map { it.substringAfter('|') }.filter { it !in task.words }
        assertEquals(5, extras.size)
        assertTrue(extras.containsAll(listOf("люблю", "чай")))
        assertEquals(5, extras.distinct().size)
        assertTrue(extras.none { it in task.words })
    }
    @Test fun repeatedWordsAreInterchangeableButWordOrderAndBoundariesAreExact() {
        val task = makeTranslationTask("Я знаю я могу", emptyList(), { emptyList() }, Random(3))
        val answer = listOf("2|я", "1|знаю", "0|я", "3|могу")
        assertTrue(translationAnswerIsCorrect(task, answer))
        assertFalse(translationAnswerIsCorrect(task, answer.reversed()))
        assertFalse(translationAnswerIsCorrect(task, listOf("0|я", "1|знаю", "0|я", "3|могу")))
        assertEquals("я знаю я могу", task.template(answer))
    }
    @Test fun scarceDonorsAreSupplementedWithDistinctWords() {
        val task = makeTranslationTask("я читаю", listOf("я читаю"), { listOf("я читаю чай") }, Random(4))
        val extras = task.tokens.map { it.substringAfter('|') }.filter { it !in task.words }
        assertEquals(5, extras.size)
        assertEquals(5, extras.distinct().size)
        assertTrue("чай" in extras)
    }
    @Test fun longTranslationStillHasExactlyFiveDistractors() {
        val task = makeTranslationTask("один два три четыре пять шесть семь восемь девять десять одиннадцать двенадцать тринадцать четырнадцать",
            emptyList(), { emptyList() }, Random(5))
        assertEquals(task.words.size + 5, task.tokens.size)
    }
}
