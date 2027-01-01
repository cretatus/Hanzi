package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import kotlin.random.Random

class PhraseCycleRotationTest {
    @Test fun readyDebtIsServedFirst() {
        val chosen = choosePhraseExercise(
            candidates = listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS),
            readyDebts = listOf(ExerciseType.SENTENCE_STEPS),
            lastSeen = { 0L },
            random = Random(1),
        )
        assertEquals(ExerciseType.SENTENCE_STEPS, chosen)
    }

    @Test fun noDebtPrefersLeastRecentlySeenCandidate() {
        val chosen = choosePhraseExercise(
            candidates = listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS),
            readyDebts = emptyList(),
            lastSeen = { type -> if (type == ExerciseType.SENTENCE_STEPS) 100L else 0L },
            drawingUnlocked = false,
            keyboardUnlocked = false,
            random = Random(1),
        )
        assertEquals(ExerciseType.SENTENCE_ORDER, chosen)
    }

    @Test fun drawingUnlockedMapsStepsToWriting() {
        val chosen = choosePhraseExercise(
            candidates = listOf(ExerciseType.SENTENCE_STEPS),
            readyDebts = emptyList(),
            lastSeen = { 0L },
            drawingUnlocked = true,
            random = Random(1),
        )
        assertEquals(ExerciseType.SENTENCE_WRITING, chosen)
    }

    @Test fun individualDebtWinsWhenAvailable() {
        val chosen = chooseCycleIndividual(
            candidates = listOf(ExerciseType.HANZI_TO_PINYIN, ExerciseType.WRITE_HANZI),
            history = emptyList(),
            debt = ExerciseType.WRITE_HANZI,
            unfinishedWriting = false,
            previous = ExerciseType.HANZI_TO_PINYIN,
            random = Random(1),
        )
        assertEquals(ExerciseType.WRITE_HANZI, chosen)
    }

    @Test fun previousExerciseIsAvoidedWhenAlternativeExists() {
        val chosen = chooseCycleIndividual(
            candidates = listOf(ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN),
            history = emptyList(),
            debt = null,
            unfinishedWriting = false,
            previous = ExerciseType.HANZI_TO_TRANSLATION,
            random = Random(1),
        )
        assertEquals(ExerciseType.HANZI_TO_PINYIN, chosen)
    }

    @Test fun unfinishedWritingPrefersWriteHanzi() {
        val chosen = chooseCycleIndividual(
            candidates = listOf(ExerciseType.WRITE_HANZI, ExerciseType.HANZI_TO_PINYIN),
            history = emptyList(),
            debt = null,
            unfinishedWriting = true,
            previous = null,
            random = Random(1),
        )
        assertEquals(ExerciseType.WRITE_HANZI, chosen)
    }

    @Test fun advancedCycleKeepsBaseWhenUpgradeUnavailable() {
        val chosen = advancedCycleExercise(
            base = ExerciseType.HANZI_TO_PINYIN,
            available = emptySet(),
            history = emptyList(),
            evidenceAfter = 0L,
            audio = false,
            toneCoverage = false,
            advancedTones = false,
            random = Random(1),
        )
        assertEquals(ExerciseType.HANZI_TO_PINYIN, chosen)
    }
}
