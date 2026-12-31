package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*
import kotlin.random.Random

class PhraseExerciseRotationTest {
    @Test fun availableDebtsWinAndKeepTheirOwnType() {
        val seen = mapOf(SENTENCE_ORDER to 10L, SENTENCE_STEPS to 20L, KEYBOARD_PHRASE to 30L)
        assertEquals(SENTENCE_STEPS, choosePhraseExercise(
            listOf(SENTENCE_ORDER, SENTENCE_STEPS), listOf(KEYBOARD_PHRASE, SENTENCE_STEPS),
            { seen[it] ?: 0L }, drawingUnlocked = true, keyboardUnlocked = true,
        ))
        assertNull(choosePhraseExercise(emptyList(), emptyList(), { 0L }))
    }

    @Test fun upgradesFollowTheirBaseTurnAndCountAsAPresentation() {
        val candidates = listOf(SENTENCE_ORDER, SENTENCE_STEPS, SENTENCE_TRANSLATION)
        val seen = mutableMapOf(SENTENCE_ORDER to 20L, SENTENCE_STEPS to 10L)
        fun next() = choosePhraseExercise(candidates, emptyList(), { seen[it] ?: 0L },
            drawingUnlocked = true, random = Random(1))

        assertEquals(SENTENCE_TRANSLATION, next())
        seen[SENTENCE_TRANSLATION] = 30L
        assertEquals(SENTENCE_WRITING, next())
        seen[SENTENCE_WRITING] = 40L
        assertEquals(SENTENCE_ORDER, next())
    }
}
