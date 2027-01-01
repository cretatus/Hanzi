package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenReadingTest {
    @Test fun exactMatchScoresFullAndIsAccepted() {
        val score = scoreSpokenReading(listOf("a", "b", "c"), listOf("a", "b", "c"))
        assertEquals(3, score!!.matched)
        assertEquals(3, score.expectedCount)
        assertEquals(3, score.recognizedCount)
        assertEquals(0, score.edits)
        assertEquals(100, score.percent)
        assertTrue(score.accepted)
    }

    @Test fun substitutionCountsOneEditAndShortAnswerRequiresExact() {
        val score = scoreSpokenReading(listOf("a", "b", "c"), listOf("a", "x", "c"))
        assertEquals(2, score!!.matched)
        assertEquals(1, score.edits)
        assertEquals(66, score.percent)
        assertFalse(score.accepted)
    }

    @Test fun missedSyllableCountsAsEdit() {
        val score = scoreSpokenReading(listOf("a", "b", "c"), listOf("a", "c"))
        assertEquals(2, score!!.matched)
        assertEquals(3, score.expectedCount)
        assertEquals(2, score.recognizedCount)
        assertEquals(1, score.edits)
        assertEquals(66, score.percent)
        assertFalse(score.accepted)
    }

    @Test fun extraSyllableCountsAsEdit() {
        val score = scoreSpokenReading(listOf("a", "b", "c"), listOf("a", "b", "c", "d"))
        assertEquals(3, score!!.matched)
        assertEquals(4, score.recognizedCount)
        assertEquals(1, score.edits)
        assertEquals(75, score.percent)
        assertFalse(score.accepted)
    }

    @Test fun longAnswerAcceptsAtTeachingThreshold() {
        val ok = scoreSpokenReading(listOf("a", "b", "c", "d", "e"), listOf("a", "b", "c", "d", "e"))
        assertEquals(0, ok!!.edits)
        assertTrue(ok.accepted)

        val oneEdit = scoreSpokenReading(listOf("a", "b", "c", "d", "e"), listOf("a", "b", "c", "d", "x"))
        assertEquals(1, oneEdit!!.edits)
        assertEquals(80, oneEdit.percent)
        assertTrue(oneEdit.accepted)

        val twoEdits = scoreSpokenReading(listOf("a", "b", "c", "d", "e"), listOf("a", "b", "c", "x", "y"))
        assertEquals(2, twoEdits!!.edits)
        assertEquals(60, twoEdits.percent)
        assertFalse(twoEdits.accepted)
    }

    @Test fun tonesDoNotMatterButDiaeresisDoes() {
        val toneInsensitive = scoreSpokenReading(listOf("shì"), listOf("shi"))
        assertEquals(0, toneInsensitive!!.edits)

        val diaeresis = scoreSpokenReading(listOf("lü"), listOf("lu"))
        assertEquals(1, diaeresis!!.edits)
    }

    @Test fun allEmptyExpectedIsUnscorable() {
        assertNull(scoreSpokenReading(listOf(null, ""), listOf("a")))
    }
}
