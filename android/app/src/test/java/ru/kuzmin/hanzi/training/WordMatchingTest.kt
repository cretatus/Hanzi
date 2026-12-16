package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

class WordMatchingTest {
    @Test fun expiredReviewBadgeShowsStartingCreditBeforeTheFirstPairButNeverAfterAnError() {
        val due = ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = 100)
        assertEquals(3, matchingCycleCorrectCounts(listOf(due), 5, 100)[1L])
        assertEquals(2, matchingCycleCorrectCounts(listOf(due), 5, 100, 2)[1L])
        assertEquals(0, matchingCycleCorrectCounts(listOf(due), 5, 100, 0)[1L])
        assertEquals(0, matchingCycleCorrectCounts(listOf(due), 1, 100)[1L])
        val fourth = CardScheduler().answerPhraseMatching(due, true, 100)
        assertEquals(4, matchingCycleCorrectCounts(listOf(fourth), 5, 100)[1L])
        val failed = CardScheduler().answerPhraseMatching(due, false, 100)
        assertEquals(0, matchingCycleCorrectCounts(listOf(failed), 5, 100)[1L])
    }
    @Test fun pinyinMatchingRejectsHomophonesAndIgnoresSpacingButNotTones() {
        val cards = listOf(HanziCard(1, "是", "shì", "быть"), HanziCard(2, "事", "shì", "дело"),
            HanziCard(3, "十", "shí", "десять"), HanziCard(4, "不是", "bú shì", "не быть"),
            HanziCard(5, "不适", "bú-shì", "недомогание"), HanziCard(6, "空", "", "пустой"))
        val chosen = wordMatchingCandidates(matchingSelectionCards(cards, true))
        assertEquals(listOf(1L, 3L, 4L), chosen.map { it.id })
        assertTrue(ru.kuzmin.hanzi.data.ExerciseType.WORD_PINYIN_MATCH.isWordMatching())
        assertFalse(ru.kuzmin.hanzi.data.ExerciseType.HANZI_TO_PINYIN.isWordMatching())
    }

    @Test fun standalonePoolNeverUsesActiveWordsOutsideCurrentStack() {
        val cards = (1L..10L).map { card(it, ('一'.code + it.toInt()).toChar().toString(), "перевод$it") }
        val states = cards.associate { it.id to ScheduledCard(it.id, CardStatus.LEARNING) } +
            (3L to ScheduledCard(3, CardStatus.REVIEW_WAITING, nextReviewAt = 1000))
        val eligible = (1L..10L).toSet() - 2L
        val pool = standaloneMatchingCards(cards, states, (1L..8L).toList(), eligible)
        assertEquals(listOf(1L, 4L, 5L, 6L, 7L, 8L), pool.map { it.id })
        // An eligible general pool must not pad six stack words to seven.
        assertEquals(6, wordMatchingCandidates(pool).size)
    }

    @Test fun badgeUsesCycleCreditNotHistoricalStreakAndShowsCompletedThreshold() {
        val scheduler = CardScheduler()
        val review = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 3, globalCorrectStreak = 10)
        val fourth = scheduler.answer(review, true, 100)
        val completed = scheduler.answer(fourth, true, 100)
        assertEquals(3, matchingCycleCorrectCounts(listOf(review), 5, 100)[1L])
        assertEquals(4, matchingCycleCorrectCounts(listOf(fourth), 5, 100)[1L])
        assertEquals(5, matchingCycleCorrectCounts(listOf(completed), 5, 100)[1L])
        val reset = scheduler.answerPhraseMatching(completed, false, 100)
        assertEquals(0, matchingCycleCorrectCounts(listOf(reset), 5, 100)[1L])
        assertEquals(7, matchingCycleCorrectCounts(listOf(ScheduledCard(2, CardStatus.MASTERED)), 7, 100)[2L])
    }
    @Test fun greenBadgeRequiresMasteredOrUnexpiredLearnedStatusNotJustAHighCounter() {
        val states = listOf(ScheduledCard(1, CardStatus.MASTERED),
            ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = 101),
            ScheduledCard(3, CardStatus.REVIEW_WAITING, nextReviewAt = 100),
            ScheduledCard(4, CardStatus.LEARNING, globalCorrectStreak = 10),
            ScheduledCard(5, CardStatus.NEW))
        assertEquals(setOf(1L, 2L), learnedMatchingWordIds(states, 100))
    }
    @Test fun smallerSavedFieldKeepsCompletedPairsWhenOnlyOneNewActiveCardIsNeeded() {
        val cards = (1L..8L).map { card(it, ('一'.code + it.toInt()).toChar().toString(), "meaning $it") }
        val saved = WordMatchingBoard((1L..7L).toList(), (1L..7L).reversed().toList(), setOf(1L, 2L, 3L))
        val full = checkNotNull(fillWordMatchingBoard(saved, cards, Random(1)))
        assertEquals(saved.matched, full.matched)
        assertEquals(saved.wordOrder, full.wordOrder.take(7))
        assertEquals(saved.translationOrder, full.translationOrder.take(7))
        assertEquals(8, full.wordOrder.size)
        assertTrue(full.valid())
        assertNull(fillWordMatchingBoard(saved, cards.take(7)))
    }
    @Test fun localInputPriorityIsKeptWhenFillingEightPairs() {
        val localFirst = (10L..14L).toList() + (1L..5L).toList()
        val cards = localFirst.map { card(it, "字$it", "meaning $it") }
        // Use distinct written prompts: the fixture suffix otherwise represents alternate readings.
        val distinct = cards.map { it.copy(hanzi = ('一'.code + it.id.toInt()).toChar().toString()) }
        assertEquals(listOf(10L, 11L, 12L, 13L, 14L, 1L, 2L, 3L),
            wordMatchingCandidates(distinct, preserveInputOrder = true).map { it.id })
    }
    private fun card(id: Long, word: String, translation: String) = HanziCard(id, word, "test", translation)
    @Test fun excludesHomographsAndOverlappingTranslations() {
        val cards = listOf(card(1, "行", "идти"), card(2, "行", "ряд"), card(3, "想", "думать; хотеть"),
            card(4, "要", "хотеть"), card(5, "水", "вода"), card(6, "茶", "чай"))
        assertEquals(listOf(3L, 5L, 6L), wordMatchingCandidates(cards).map { it.id })
        assertTrue(matchingGlossesOverlap("принимать (гостей); встречать", "встречать; приветствовать"))
        assertFalse(matchingGlossesOverlap("чай", "кофе"))
    }
    @Test fun independentColumnsHaveSameIdsAndAreNotIdentical() {
        val cards = (1L..7L).map { card(it, "字$it", "meaning $it") }
        val board = makeWordMatchingBoard(cards, Random(2))
        assertTrue(board.valid())
        assertEquals(cards.map { it.id }.toSet(), board.wordOrder.toSet())
        assertEquals(board.wordOrder.toSet(), board.translationOrder.toSet())
        assertNotEquals(board.wordOrder, board.translationOrder)
    }
    @Test fun correctPairLocksOnceButWrongPairStaysAvailable() {
        val board = WordMatchingBoard(listOf(1,2,3,4), listOf(4,3,2,1))
        assertEquals(board, board.answer(1, 2))
        val after = board.answer(1, 1)
        assertEquals(setOf(1L), after.matched)
        assertFalse(after.accepts(1, 2))
        assertTrue(after.accepts(2, 3))
    }
    @Test fun completedPairsAlignAtTopInAnswerOrderAndRemainingOrderIsStable() {
        val board = WordMatchingBoard(listOf(1, 2, 3, 4), listOf(4, 3, 2, 1))
        val first = board.answer(3, 3)
        assertEquals(listOf(3L, 1L, 2L, 4L), first.wordOrder)
        assertEquals(listOf(3L, 4L, 2L, 1L), first.translationOrder)
        assertEquals(first, first.answer(1, 4))
        val second = first.answer(4, 4)
        assertEquals(listOf(3L, 4L, 1L, 2L), second.wordOrder)
        assertEquals(listOf(3L, 4L, 2L, 1L), second.translationOrder)
        assertTrue(second.valid())
        assertFalse(second.accepts(3, 3))
    }
    @Test fun errorsResetBothCyclesAndHistoricalSuccessesRemain() {
        val scheduler = CardScheduler()
        val cards = listOf(ScheduledCard(1, status = CardStatus.LEARNING, cycleCorrect = 4, globalCorrectStreak = 4, totalCorrect = 6),
            ScheduledCard(2, status = CardStatus.LEARNING, cycleCorrect = 2, globalCorrectStreak = 2, totalCorrect = 8))
        val after = cards.map { scheduler.answer(it, false, 100) }
        assertEquals(listOf(0,0), after.map { it.cycleCorrect })
        assertEquals(listOf(0,0), after.map { it.globalCorrectStreak })
        assertEquals(listOf(6,8), after.map { it.totalCorrect })
        assertEquals(listOf(1,1), after.map { it.totalErrors })
    }
    @Test fun correctMatchCanFinishCycleAndStartTimer() {
        val card = ScheduledCard(1, status = CardStatus.LEARNING, cycleCorrect = 4)
        val after = CardScheduler().answer(card, true, 100)
        assertEquals(CardStatus.REVIEW_WAITING, after.status)
        assertTrue(after.nextReviewAt > 100)
    }
    @Test fun finishedBoardAndInvalidBackupAreRecognized() {
        val board = WordMatchingBoard(listOf(1,2,3,4), listOf(4,3,2,1), setOf(1,2,3,4))
        assertTrue(board.complete)
        assertTrue(board.valid())
        assertFalse(board.copy(translationOrder = listOf(1,1,2,3)).valid())
        assertFalse(board.copy(matched = setOf(99)).valid())
    }
}
