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

    @Test fun `only marked vowel pinyin is eligible for tone exercise`() {
        assertTrue(canBuildToneExercise("gāoxìng"))
        assertTrue(!canBuildToneExercise("a"))
        assertTrue(!canBuildToneExercise("ǹg"))
    }
}
