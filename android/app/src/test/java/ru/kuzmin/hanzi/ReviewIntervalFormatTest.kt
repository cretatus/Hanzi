package ru.kuzmin.hanzi

import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewIntervalFormatTest {
    @Test fun russianFormatsExactUnits() {
        assertEquals("ещё не запускался", formatReviewInterval(0))
        assertEquals("ещё не запускался", formatReviewInterval(-1))
        assertEquals("2 дн.", formatReviewInterval(2L * 24 * 60 * 60 * 1000))
        assertEquals("3 ч", formatReviewInterval(3L * 60 * 60 * 1000))
        assertEquals("25 ч", formatReviewInterval(25L * 60 * 60 * 1000))
        assertEquals("90 мин.", formatReviewInterval(90L * 60 * 1000))
    }

    @Test fun englishFormatsThresholds() {
        assertEquals("not started", formatReviewIntervalEnglish(0))
        assertEquals("30 min", formatReviewIntervalEnglish(30L * 60 * 1000))
        assertEquals("1 h", formatReviewIntervalEnglish(90L * 60 * 1000))
        assertEquals("2 d", formatReviewIntervalEnglish(2L * 24 * 60 * 60 * 1000))
    }
}
