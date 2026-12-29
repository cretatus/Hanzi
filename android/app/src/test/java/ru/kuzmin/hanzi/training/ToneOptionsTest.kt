package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneOptionsTest {
    @Test fun `each distractor changes exactly one tone in pinyin without spaces`() {
        val correct = "gōngsī"
        val options = toneOptions(correct)

        assertEquals(5, options.size)
        assertTrue(correct in options)
        options.filterNot { it == correct }.forEach { option ->
            assertEquals("Unexpected option: $option", 1, toneDifferenceCount(correct, option))
        }
        val changedPositions = options.filterNot { it == correct }
            .map { option -> correct.indices.single { index -> correct[index] != option[index] } }
            .toSet()
        assertEquals("All distractors must change the same syllable", 1, changedPositions.size)
    }

    @Test fun `neutral vowel syllables can be checked`() {
        assertTrue(canBuildToneExercise("gāoxìng"))
        assertTrue(canBuildToneExercise("a"))
        assertTrue(!canBuildToneExercise("ǹg"))
    }

    @Test fun `coverage chooses unpassed syllables first then oldest`() {
        val initial = listOf(ToneSyllableProgress(10,true),ToneSyllableProgress(20,false),ToneSyllableProgress(0,false))
        assertEquals(2,nextToneSyllable(initial))
        assertTrue(!toneCoverageComplete(initial))
        val passed = listOf(ToneSyllableProgress(10,true),ToneSyllableProgress(20,true),ToneSyllableProgress(30,true))
        assertEquals(0,nextToneSyllable(passed))
        assertTrue(toneCoverageComplete(passed))
    }

    @Test fun `neutral syllable has five options without changing other syllables`() {
        val options = singleToneOptions(listOf(ToneSyllable("ma",1),ToneSyllable("ma",0)),1)
        assertEquals(5,options.size)
        assertTrue(options.all { it.startsWith("mā ") })
        assertTrue("mā ma" in options)
        assertEquals(2,nextToneGridLevel(1,true))
        assertEquals(1,nextToneGridLevel(2,false))
    }
}
