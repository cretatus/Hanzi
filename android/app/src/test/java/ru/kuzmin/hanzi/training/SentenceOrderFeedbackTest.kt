package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceOrderFeedbackTest {
    private val original = listOf("我", "想", "喝", "茶", "你", "想", "喝", "水", "吗")
        .mapIndexed { index, word -> "$index|$word" }
    private val correct = "我想喝茶你想喝水吗"

    @Test fun duplicateWordsAreInterchangeableInAnOtherwiseCorrectSentence() {
        for (swapWant in listOf(false, true)) for (swapDrink in listOf(false, true)) {
            val chosen = original.toMutableList()
            if (swapWant) { chosen[1] = original[5]; chosen[5] = original[1] }
            if (swapDrink) { chosen[2] = original[6]; chosen[6] = original[2] }
            assertEquals(List(8) { true }, sentenceOrderCorrectJoins(chosen, original.shuffled(), correct))
        }
    }

    @Test fun incorrectSentenceStillMarksWrongJoinsButAcceptsValidDuplicatePairs() {
        val chosen = listOf(original[0], original[5], original[6], original[7], original[4],
            original[1], original[2], original[3], original[8])
        assertEquals(listOf(true, true, true, false, true, true, true, false),
            sentenceOrderCorrectJoins(chosen, original, correct))
    }

    @Test fun adjacentDuplicatesAndDistractorsDoNotDependOnButtonIdentity() {
        val expected = listOf("0|我", "1|哈", "2|哈", "3|笑")
        assertEquals(listOf(true, true, true), sentenceOrderCorrectJoins(
            listOf("0|我", "2|哈", "1|哈", "3|笑"), expected + "x0|你", "我哈哈笑"))
        assertEquals(listOf(false, true, true), sentenceOrderCorrectJoins(
            listOf("x0|你", "2|哈", "1|哈", "3|笑"), expected + "x0|你", "我哈哈笑"))
    }

    @Test fun emptyAndSingleWordAnswersHaveNoJoins() {
        assertEquals(emptyList<Boolean>(), sentenceOrderCorrectJoins(emptyList(), original, correct))
        assertEquals(emptyList<Boolean>(), sentenceOrderCorrectJoins(listOf("0|我"), original, correct))
    }
}
