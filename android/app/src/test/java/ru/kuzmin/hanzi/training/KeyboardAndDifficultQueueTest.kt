package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class KeyboardAndDifficultQueueTest {
    @Test fun dictionaryPhraseTypingAlternatesWithAssemblyAndRespectsRetry() {
        val order = ru.kuzmin.hanzi.data.ExerciseType.SENTENCE_ORDER
        val chain = ru.kuzmin.hanzi.data.ExerciseType.SENTENCE_STEPS
        val keyboard = ru.kuzmin.hanzi.data.ExerciseType.KEYBOARD_PHRASE
        assertEquals(order, selectDedicatedPhraseExercise(order, false, false))
        assertEquals(keyboard, selectDedicatedPhraseExercise(order, true, false))
        assertEquals(chain, selectDedicatedPhraseExercise(chain, true, true))
        assertEquals(chain, selectDedicatedPhraseExercise(chain, true, false, previous=keyboard))
        assertEquals(order, selectDedicatedPhraseExercise(chain, true, false, retry=order))
        assertEquals(keyboard, selectDedicatedPhraseExercise(chain, true, true, retry=keyboard))
        assertEquals(order, selectDedicatedPhraseExercise(chain, false, true, retry=keyboard))
    }
    @Test fun correctionsAlternateScoredAndGuidedPerCard() {
        val type=ru.kuzmin.hanzi.data.ExerciseType.WORD_MATCH
        var q=DeferredDrillQueue().recordCorrection(1,type).recordCorrection(2,type).recordCorrection(1,type)
        assertEquals(listOf(1L,2L),q.corrections.map { it.cardId })
        assertFalse(q.corrections.first().guided)
        q=q.correctionAnswered(1,false,true)
        assertFalse(q.corrections.first().guided)
        q=q.correctionAnswered(1,true,true)
        assertTrue(q.corrections.first().guided)
        q=q.finishCorrection(1)
        assertEquals(2L,q.corrections.first().cardId)
        assertFalse(q.corrections.first().guided)
        q=q.correctionAnswered(2,true,false)
        assertTrue(q.corrections.isEmpty())
    }
    @Test fun gridUnlockRequiresThreeConsecutiveSimpleToneAnswers() {
        assertFalse(toneGridUnlocked(listOf(true,true)))
        assertFalse(toneGridUnlocked(listOf(true,false,true,true)))
        assertTrue(toneGridUnlocked(listOf(true,true,true)))
        assertTrue(toneGridUnlocked(listOf(false,true,true,true)))
    }
    @Test fun keyboardAnswersKeepToneAndUmlaut() {
        assertEquals(keyboardAnswerKey("nǐ hǎo",true), keyboardAnswerKey("nǐhǎo",true))
        assertNotEquals(keyboardAnswerKey("lǜ",true), keyboardAnswerKey("lù",true))
        assertNotEquals(keyboardAnswerKey("mā",true), keyboardAnswerKey("má",true))
    }

    @Test fun missingWordsIncreaseAndDecreaseWithinLimits() {
        assertEquals(2,nextKeyboardGapCount(1,3,true))
        assertEquals(3,nextKeyboardGapCount(3,3,true))
        assertEquals(1,nextKeyboardGapCount(1,3,false))
        assertEquals(2,nextKeyboardGapCount(3,3,false))
    }

    @Test fun difficultCardIsNotServedEarlyAndResumesWithPreservedHistory() {
        val debts = listOf(ru.kuzmin.hanzi.data.ExerciseType.HANZI_TO_TRANSLATION)
        val paused = ScheduledCard(1,status=CardStatus.LEARNING,cycleCorrect=3,cycleErrors=5,
            totalErrors=12,reviewIntervalMillis=7_200_000,difficultUntil=1000,exerciseDebts=debts)
        val new = ScheduledCard(2)
        val scheduler = CardScheduler(SchedulerConfig(workingStackSize=1))
        assertEquals(listOf(2L),scheduler.buildWorkingStack(listOf(paused,new),999).map { it.cardId })
        val returned = scheduler.buildWorkingStack(listOf(paused,new),1000,currentActiveIds=emptySet()).single()
        assertEquals(1L,returned.cardId)
        assertEquals(3,returned.cycleCorrect)
        assertEquals(debts,returned.exerciseDebts)
        assertEquals(0,returned.cycleErrors)
        assertEquals(12,returned.totalErrors)
        assertEquals(7_200_000L,returned.reviewIntervalMillis)
        assertEquals(0L,returned.difficultUntil)
        val local = scheduler.buildLocalWorkingStack(listOf(paused,new),setOf(1L),1000).single()
        assertEquals(3,local.cycleCorrect)
        assertEquals(debts,local.exerciseDebts)
        assertEquals(0,local.cycleErrors)
        assertEquals(0L,local.difficultUntil)
    }
}
