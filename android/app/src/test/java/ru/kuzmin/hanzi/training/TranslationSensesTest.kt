package ru.kuzmin.hanzi.training

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class TranslationSensesTest {
    @Test fun splitsBothSemicolonsWithoutChangingSourceOrEmptyValues() {
        val source = " чай; напиток； ; чай "
        assertEquals(listOf("чай", "напиток"), translationSenses(source))
        assertTrue(translationSense(source, Random(2)) in listOf("чай", "напиток"))
        assertEquals("", translationSense(" ;； "))
    }
    @Test fun correctPositionHasNoFirstSlotBias() {
        val counts = IntArray(5)
        val random = Random(621)
        repeat(10_000) {
            val options = completeWordAnswerOptions("correct", listOf("a", "b", "c", "d"), random) { error("No fallback") }
            counts[options.indexOf("correct")]++
        }
        counts.forEach { assertTrue("Distribution: ${counts.toList()}", it in 1800..2200) }
    }
}
