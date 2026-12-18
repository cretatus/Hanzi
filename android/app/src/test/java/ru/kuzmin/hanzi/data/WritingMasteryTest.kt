package ru.kuzmin.hanzi.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WritingMasteryTest {
    @Test fun `drawing progress grows and falls by one even after a complete drawing`() {
        assertEquals(2, writingMasteryAfterAnswer(WritingProgress(requiredTailStrokes = 2, masteryStrokes = 1), 5, true))
        assertEquals(1, writingMasteryAfterAnswer(WritingProgress(requiredTailStrokes = 3, masteryStrokes = 2), 5, false))
        assertEquals(5, writingMasteryAfterAnswer(WritingProgress(requiredTailStrokes = 5, masteryStrokes = 4), 5, true))
        assertEquals(4, writingMasteryAfterAnswer(WritingProgress(requiredTailStrokes = 5, fullDrawingCorrect = true, masteryStrokes = 5), 5, false))
        assertEquals(0, writingMasteryAfterAnswer(WritingProgress(), 5, false))
    }

    @Test fun `old progress uses only supported evidence`() {
        assertEquals(2, writingMastery(WritingProgress(requiredTailStrokes = 3), 5))
        assertEquals(5, writingMastery(WritingProgress(requiredTailStrokes = 5, fullDrawingCorrect = true), 5))
    }
}
