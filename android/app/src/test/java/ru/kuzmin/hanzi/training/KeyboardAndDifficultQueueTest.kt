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
    @Test fun difficultCardPausesImmediatelyAtLimit() {
        val before = ScheduledCard(1,status=CardStatus.LEARNING,cycleCorrect=3,cycleErrors=4,totalErrors=9)
        val after = before.copy(cycleErrors=5,totalErrors=10,exerciseDebts=listOf(ru.kuzmin.hanzi.data.ExerciseType.WRITE_HANZI))
        val paused = ru.kuzmin.hanzi.data.pauseDifficultCard(before,after,1000,5,2)
        assertEquals(7_201_000L,paused.difficultUntil)
        assertEquals(0,paused.cycleCorrect)
        assertTrue(paused.exerciseDebts.isEmpty())
        assertEquals(10,paused.totalErrors)
        assertEquals(after,ru.kuzmin.hanzi.data.pauseDifficultCard(before,after,1000,6,2))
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
        assertEquals(0,returned.cycleCorrect)
        assertTrue(returned.exerciseDebts.isEmpty())
        assertEquals(0,returned.cycleErrors)
        assertEquals(12,returned.totalErrors)
        assertEquals(7_200_000L,returned.reviewIntervalMillis)
        assertEquals(0L,returned.difficultUntil)
        val local = scheduler.buildLocalWorkingStack(listOf(paused,new),setOf(1L),1000).single()
        assertEquals(0,local.cycleCorrect)
        assertTrue(local.exerciseDebts.isEmpty())
        assertEquals(0,local.cycleErrors)
        assertEquals(0L,local.difficultUntil)
    }

    @Test fun keyboardLevelsGrowTheSameSuffixAndThenHideTemplate() {
        val units = listOf("wǒ","xǐ","huan")
        assertEquals(listOf("huan"),KeyboardWordTask(units,1,true).missing)
        assertEquals(listOf("xǐ","huan"),KeyboardWordTask(units,2,true).missing)
        assertTrue(KeyboardWordTask(units,4,true).advanced)
        assertEquals(4,nextKeyboardWordLevel(3,3,true))
        assertEquals(3,nextKeyboardWordLevel(4,3,false))
        assertEquals(1,nextKeyboardWordLevel(1,3,false))
    }

    @Test fun wrongTonesCostOnePerSyllableButWrongLettersReset() {
        val task = KeyboardWordTask(listOf("nǐ","hǎo"),2,true)
        assertEquals(-2,keyboardWordCredit(task,WRONG_KEYBOARD_PREFIX+"nī | hào"))
        assertEquals(-1,keyboardWordCredit(task,WRONG_KEYBOARD_PREFIX+"nǐ | hào"))
        assertEquals(1,keyboardWordCredit(task,WRONG_KEYBOARD_PREFIX+"mǐ | hǎo"))
    }
}
