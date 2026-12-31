package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.HANZI_TO_TRANSLATION
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.TrainingSession
import kotlin.random.Random

class TrainingSessionControllerTest {
    private val main = TrainingSessionController(false,false,false,false)
    private val correction = CardCorrection(7,HANZI_TO_TRANSLATION)
    private val queue = DeferredDrillQueue(corrections=listOf(correction))

    @Test fun phraseFollowUpKeepsModeOrderAndSkipsOnlyTheIntendedStages() {
        val words = setOf(1L, 2L)
        val field = setOf(1L, 3L)
        val ordinary = main.phraseFollowUp(words, closingPhraseDebt = false,
            matchingEnabled = false, correctedPhrase = false)
        assertEquals(PhraseFollowUpStep.WORDS, ordinary.step)
        val matching = ordinary.advance()
        assertEquals(PhraseFollowUpStep.MATCHING, matching.step)
        val debts = matching.advance(field)
        assertEquals(PhraseFollowUpStep.INDIVIDUAL_DEBTS, debts.step)
        val extras = debts.advance()
        assertEquals(PhraseFollowUpStep.EXTRA_WORDS, extras.step)
        assertEquals(words, extras.wordIds)
        assertEquals(field, extras.fieldIds)
        assertEquals(PhraseFollowUpStep.PHRASE_DEBT, extras.advance().step)
        assertTrue(matching.advance().fieldIds.isEmpty())

        val phrases = main.copy(local = true, phrases = true)
        val corrected = phrases.phraseFollowUp(words, closingPhraseDebt = false,
            matchingEnabled = true, correctedPhrase = true)
        assertEquals(PhraseFollowUpStep.INDIVIDUAL_DEBTS, corrected.advance().step)
        assertEquals(PhraseFollowUpStep.NEXT_PHRASE, corrected.advance().advance().advance().step)
        val phraseDebt = main.phraseFollowUp(words, closingPhraseDebt = true,
            matchingEnabled = true, correctedPhrase = false)
        assertEquals(PhraseFollowUpStep.RESUME_WORDS, phraseDebt.advance().step)
    }

    @Test fun queuedCorrectionPrecedesFallbackAndWaitsForBoard() {
        assertEquals(correction,main.nextCorrection({queue},{8L},false,false))
        assertNull(main.nextCorrection({error("must not read queue")},{8L},true,false))
        assertNull(main.nextCorrection({error("must not read queue")},{8L},false,true))
        assertEquals(CardCorrection(8,HANZI_TO_TRANSLATION),main.nextCorrection({DeferredDrillQueue()},{8L},false,false))
    }

    @Test fun embeddedAndVoluntaryModesDoNotInterruptOrOverwriteMainSession() {
        assertTrue(main.persistsMainSession)
        for (mode in listOf(main.copy(embedded=true),main.copy(voluntary=true))) {
            assertFalse(mode.persistsMainSession)
            assertNull(mode.nextCorrection({queue},{8L},false,false))
        }
        val phrases=main.copy(local=true,phrases=true)
        assertFalse(phrases.persistsMainSession)
        assertEquals(correction,phrases.nextCorrection({queue},{8L},false,false))
        assertNull(phrases.nextCorrection({DeferredDrillQueue()},{8L},false,false))
    }

    @Test fun restoredSnapshotPreservesExplicitStackAndRound() {
        val saved = TrainingSession(HANZI_TO_TRANSLATION,listOf(3,2),4,activeCardIds=listOf(1,2,3))
        assertEquals(saved,main.snapshot(saved,listOf(9)))
        assertEquals(saved,main.snapshot(saved.copy(activeCardIds=null),listOf(1,2,3)))
    }

    @Test fun nextRoundUsesOldestPresentationAcrossStackAndPreservesImmediateCorrection() {
        val scheduler = CardScheduler()
        val active = listOf(1L,2L,3L)
        val seen = mapOf(1L to 30L, 2L to 10L, 3L to 20L)
        assertEquals(listOf(2L,3L,1L),main.continueRound(scheduler,listOf(3,9,2),active,1,Random(1),lastSeen=seen))
        assertEquals(listOf(1L,2L,3L),main.continueRound(scheduler,listOf(3,9),active,1,Random(1),1,seen))
        val next = main.continueRound(scheduler,listOf(9),active+4L,1,Random(1),lastSeen=seen)
        assertEquals(listOf(4L,2L,3L,1L),next)
        assertEquals(listOf(3L,2L,1L),main.continueRound(scheduler,listOf(3,2),active,1,Random(1)))
        assertEquals(listOf(3L,2L),main.copy(embedded=true).continueRound(scheduler,listOf(3,2),active,1,Random(1),lastSeen=seen))
        assertTrue(main.continueRound(scheduler,emptyList(),emptyList(),1,Random(1)).isEmpty())
    }

    @Test fun readyRetryDoesNotDuplicateCardAndSingleCardCanRetryImmediately() {
        val queue = DeferredDrillQueue(ordinary=listOf(OrdinaryMatchingRetry(2,1),OrdinaryMatchingRetry(3,0)))
        assertEquals(3L,main.readyRetry(queue,listOf(1,2,3)))
        assertEquals(2L,main.readyRetry(queue,listOf(2)))
        assertNull(main.readyRetry(queue,listOf(1,2)))
        assertEquals(listOf(3L,1L,2L),main.prioritizeRetry(listOf(1,3,2),3))
        assertFalse(main.copy(phrases=true).acceptsOrdinaryRetries)
    }

    @Test fun fixedStackRespectsExerciseModeAndDoesNotActivateUnrelatedWords() {
        val candidates = listOf(ScheduledCard(3,CardStatus.LEARNING),ScheduledCard(2),ScheduledCard(1,CardStatus.LEARNING))
        assertNull(main.fixedStack(candidates,listOf(3),setOf(1,2,3),2))
        assertEquals(listOf(3L),main.copy(embedded=true).fixedStack(candidates,listOf(2,3),emptySet(),2)?.map { it.cardId })
        assertEquals(listOf(1L,2L),main.copy(phrases=true).fixedStack(candidates,emptyList(),setOf(1,2,3),2)?.map { it.cardId })
    }

    @Test fun stackConflictsNormalizeTextButIgnoreBlankFields() {
        val card = HanziCard(1,"你","nǐ","you")
        assertTrue(trainingStackConflict(card,card.copy(id=2,hanzi="妳",translation="other")))
        assertTrue(trainingStackConflict(card,card.copy(id=2,hanzi="您",pinyin="nín",translation=" YOU ")))
        assertFalse(trainingStackConflict(card,card.copy(id=2,hanzi="我",pinyin="wǒ",translation="I")))
        assertFalse(trainingStackConflict(card.copy(pinyin="",translation=""),HanziCard(2,"我","","")))
        assertFalse(trainingStackConflict(null,card))
    }
}
