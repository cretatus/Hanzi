package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType

class ExerciseRotationTest {
    @Test fun phraseRequiresAnIndividualExerciseAfterGroupWork() {
        assertTrue(phraseAllowedAfter(null))
        assertTrue(phraseAllowedAfter(ExerciseType.HANZI_TO_TRANSLATION))
        assertFalse(phraseAllowedAfter(ExerciseType.WORD_MATCH))
        assertFalse(phraseAllowedAfter(ExerciseType.WORD_PINYIN_MATCH))
        assertFalse(phraseAllowedAfter(ExerciseType.SENTENCE_ORDER))
        assertFalse(phraseAllowedAfter(ExerciseType.SENTENCE_STEPS))
        assertFalse(phraseAllowedAfter(ExerciseType.KEYBOARD_PHRASE))
    }
    private val tones = ExerciseType.HANZI_TO_TONES
    private val meaning = ExerciseType.HANZI_TO_TRANSLATION
    private val pinyin = ExerciseType.HANZI_TO_PINYIN
    private val minute = 60_000L

    @Test fun unseenBasicAndKeyboardWinOverOtherUnseenExercises() {
        val keyboard = ExerciseType.KEYBOARD_HANZI
        assertEquals(meaning, selectRotatingExercise(listOf(tones, meaning), emptyList(), minute, 0, 0)?.type)
        assertEquals(keyboard, selectRotatingExercise(listOf(meaning, tones, keyboard), emptyList(), minute, 0, 0)?.type)
        val history = listOf(RotationAnswer(keyboard, true, minute, 1))
        assertEquals(meaning, selectRotatingExercise(listOf(meaning, keyboard), history, 2 * minute, 0, 6)?.type)
        val failed = listOf(RotationAnswer(tones, false, minute, 1))
        assertEquals(tones, selectRotatingExercise(listOf(tones, keyboard), failed, 2 * minute, 0, 6)?.type)
    }

    @Test fun unseenWinsOverOldSuccessButErrorGetsPriorityAfterSpacing() {
        val history = listOf(RotationAnswer(meaning, true, minute, 1),
            RotationAnswer(tones, false, 2 * minute, 2))
        assertEquals(pinyin, selectRotatingExercise(listOf(tones, meaning, pinyin), history, 3 * minute, 0, 3)?.type)
        assertEquals(tones, selectRotatingExercise(listOf(tones, meaning, pinyin), history, 5 * minute, 0, 6)?.type)
    }

    @Test fun difficultyNeedsTwoIndependentSpacedSuccesses() {
        val history = listOf(RotationAnswer(tones, false, 0, 1),
            RotationAnswer(tones, true, minute, 2), // immediate correction is not a spaced success
            RotationAnswer(tones, true, 5 * minute, 6),
            RotationAnswer(tones, true, 7 * minute, 11, independent = false))
        assertEquals(tones, selectRotatingExercise(listOf(tones, meaning), history, 22 * minute, 0, 16)?.type)
        val recovered = history + RotationAnswer(tones, true, 21 * minute, 15)
        assertEquals(meaning, selectRotatingExercise(listOf(tones, meaning), recovered, 22 * minute, 0, 20)?.type)
    }

    @Test fun neverBlocksWhenOnlyOneExerciseIsAvailable() {
        val history = listOf(RotationAnswer(meaning, true, 0, 1), RotationAnswer(meaning, true, minute, 2),
            RotationAnswer(meaning, true, 2 * minute, 3))
        assertEquals(meaning, selectRotatingExercise(listOf(meaning), history, 3 * minute, 0, 3)?.type)
        assertNull(selectRotatingExercise(emptyList(), history, 3 * minute, 0, 3))
    }

    @Test fun variesAdjacentExerciseTypesButStillPrioritizesDifficulties() {
        assertEquals(tones, selectRotatingExercise(listOf(meaning, tones), emptyList(), 1, 0, 0,
            previousType = meaning)?.type)
        val error = listOf(RotationAnswer(meaning, false, 1, 1))
        assertEquals(meaning, selectRotatingExercise(listOf(meaning, tones), error, 2, 0, 5,
            previousType = meaning)?.type)
    }

    @Test fun oldGroupedRecordsAreNotMistakenForManySeparateExercises() {
        val history = listOf(RotationAnswer(tones, false, 0, -100),
            RotationAnswer(tones, true, minute, -80),
            RotationAnswer(tones, true, 16 * minute, -20))
        // The first apparent success was too close to the failure to establish spacing.
        assertEquals(tones, selectRotatingExercise(listOf(tones, meaning), history, 40 * minute, 0, 10)?.type)
        val recovered = history + RotationAnswer(tones, true, 32 * minute, 5)
        assertEquals(meaning, selectRotatingExercise(listOf(tones, meaning), recovered, 40 * minute, 0, 10)?.type)
    }

    @Test fun multiplePairsAndSentenceStepsDoNotCountAsSeparateExercises() {
        val events = listOf(
            RotationEvent(1, "WORD_MATCH", "match-a"), RotationEvent(2, "WORD_MATCH", "match-a"),
            RotationEvent(3, "WORD_MATCH", "match-b"),
            RotationEvent(4, "HANZI_TO_TONES", ""),
            RotationEvent(5, "SENTENCE_STEPS", "step-a"), RotationEvent(6, "SENTENCE_STEPS", "step-b"),
            RotationEvent(7, "SENTENCE_ORDER", "context-a"), RotationEvent(8, "SENTENCE_ORDER", "context-a"))
        val result = rotationOrdinals(events)
        assertEquals(4L, result.current)
        assertEquals(listOf(1L, 1L, 1L, 2L, 3L, 3L, 4L, 4L), events.map { result.byId.getValue(it.id) })
    }

    @Test fun dailyLimitCountsAGroupAsOneExercise() {
        val grouped = List(4) { RotationAnswer(tones, true, 10, 4) }
        val other = listOf(RotationAnswer(meaning, true, 1, 1), RotationAnswer(meaning, true, 2, 2),
            RotationAnswer(meaning, true, 3, 3))
        assertEquals(tones, selectRotatingExercise(listOf(tones, meaning), grouped + other, 20, 0, 10)?.type)
    }
}
