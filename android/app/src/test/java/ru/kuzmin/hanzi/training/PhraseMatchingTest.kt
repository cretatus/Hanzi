package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard

class PhraseMatchingTest {
    @Test fun correctSharedPhrasePreservesFutureTimerButCreditsActiveAndDueCards() {
        val scheduler = CardScheduler()
        val now = 1_000L
        val learned = ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = now + 50_000,
            reviewIntervalMillis = 50_000, successfulReviewCycles = 5, cycleCorrect = 0)
        val mastered = ScheduledCard(2, CardStatus.MASTERED)
        fun credit(card: ScheduledCard) = scheduler.answerSharedPhraseWord(card, now) {
            scheduler.answer(it, true, now)
        }
        assertEquals(learned, credit(learned))
        assertEquals(mastered, credit(mastered))
        val due = learned.copy(cardId = 3, nextReviewAt = now)
        val dueAfter = credit(due)
        assertEquals(due.totalCorrect + 1, dueAfter.totalCorrect)
        assertTrue(dueAfter.status == CardStatus.LEARNING || dueAfter.nextReviewAt > now)
        val learning = ScheduledCard(4, CardStatus.LEARNING, cycleCorrect = 1)
        assertEquals(2, credit(learning).cycleCorrect)
        assertEquals(1, credit(ScheduledCard(5)).cycleCorrect)
    }

    @Test fun oneWordGraduatingRemovesAllCompletedPhrasesAndPreservesOthersInOrder() {
        val words = mapOf(10L to listOf(1L, 2L), 20L to listOf(2L, 3L),
            30L to listOf(2L, 4L), 40L to listOf(1L, 2L))
        val states = listOf(ScheduledCard(1, CardStatus.MASTERED),
            ScheduledCard(2, CardStatus.LEARNING, cycleCorrect = 4),
            ScheduledCard(3, CardStatus.REVIEW_WAITING, nextReviewAt = 1000), ScheduledCard(4, CardStatus.LEARNING))
        val queue = listOf(20L, 30L, 40L, 10L)
        val assembled = setOf(10L, 20L, 30L)
        assertEquals(queue, remainingNewPhraseIds(queue, assembled, words, states, 100))
        val after = states.map { if (it.cardId == 2L) CardScheduler().answer(it, true, 100) else it }
        assertEquals(listOf(30L, 40L), remainingNewPhraseIds(queue, assembled, words, after, 100))
        // A phrase without a full assembly stays, even if all its words are now learned.
        assertEquals(listOf(40L), remainingNewPhraseIds(listOf(40L), emptySet(), words, after, 100))
        // Timer expiry and missing metadata cannot silently discard another phrase.
        assertEquals(listOf(20L, 99L), remainingNewPhraseIds(listOf(20L, 99L), assembled + 99L, words, after, 1000))
    }

    @Test fun newPhrasesCanSkipLearnedWordsWithoutCompletingFullAssembly() {
        val queue = listOf(10L, 20L, 30L, 40L)
        val words = mapOf(10L to listOf(1L, 2L), 20L to listOf(1L, 3L), 30L to listOf(1L, 4L))
        val states = listOf(ScheduledCard(1, CardStatus.MASTERED),
            ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = 101),
            ScheduledCard(3, CardStatus.REVIEW_WAITING, nextReviewAt = 100))
        assertEquals(queue, remainingNewPhraseIds(queue, emptySet(), words, states, 100))
        assertEquals(listOf(20L, 30L, 40L),
            remainingNewPhraseIds(queue, emptySet(), words, states, 100, skipWithLearnedWords = true))
    }

    @Test fun phraseMasteryRequiresEveryWordLearnedAndAnUnexpiredTimer() {
        val states = listOf(ScheduledCard(1, CardStatus.MASTERED), ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = 100))
        assertTrue(phraseWordsLearned(listOf(1L, 2L), states, 99))
        assertFalse(phraseWordsLearned(listOf(1L, 2L), states, 100))
        assertFalse(phraseWordsLearned(listOf(1L, 2L, 3L), states, 99))
        assertFalse(phraseWordsLearned(emptyList(), states, 99))
        assertFalse(phraseWordsLearned(listOf(1L, 2L), states.map { it.copy(status = CardStatus.LEARNING) }, 99))
    }

    @Test fun newPhraseChainIsSkippedOnlyWhenAllActualWordsAreLearned() {
        val words = listOf(1L, 2L)
        val states = listOf(ScheduledCard(1, CardStatus.MASTERED),
            ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = 100))
        assertTrue(skipNewPhraseChain(true, words, states, 99))
        assertFalse(skipNewPhraseChain(false, words, states, 99))
        assertFalse(skipNewPhraseChain(true, words, states, 100))
        assertFalse(skipNewPhraseChain(true, listOf(1L, 2L, 3L), states, 99))
        assertFalse(skipNewPhraseChain(true, emptyList(), states, 99))
        assertFalse(skipNewPhraseChain(true, words, states.map { it.copy(status = CardStatus.LEARNING) }, 99))
    }

    @Test fun learnedWordsAndDistractorsAreOmittedRegardlessOfAnswerStreak() {
        val words = listOf(card(1, "猫"), card(2, "狗"), card(3, "牛"))
        // Cat/dog are phrase words, cow is an actually shown distractor.
        val required = phraseMatchingRequiredCards(words, setOf(1L, 3L))
        assertEquals(listOf(2L), required.map { it.id })
        val queue = PhraseMatchingQueue(required.map { it.id }, shownIds = listOf(1, 3))
        assertTrue(queue.valid())
        assertEquals(emptyList<HanziCard>(), unusedPhraseMatchingFillers(listOf(card(10, "猫"), card(11, "牛")), words))
        assertEquals(listOf(3L), phraseMatchingRequiredCards(words, setOf(1L, 2L)).map { it.id })
        assertTrue(phraseMatchingRequiredCards(words, setOf(1L, 2L, 3L)).isEmpty())
        assertEquals(words, phraseMatchingRequiredCards(words, emptySet()))
        val states=listOf(ScheduledCard(1,CardStatus.MASTERED,globalCorrectStreak=0),
            ScheduledCard(2,CardStatus.REVIEW_WAITING,nextReviewAt=101,globalCorrectStreak=1),
            ScheduledCard(3,CardStatus.LEARNING,globalCorrectStreak=20))
        assertEquals(listOf(3L),phraseMatchingRequiredCards(words,learnedMatchingWordIds(states,100)).map { it.id })
        assertEquals(listOf(2L,3L),phraseMatchingRequiredCards(words,learnedMatchingWordIds(states,101)).map { it.id })
    }

    @Test fun fillersUseEligibleThenOtherQueuedAndLearnedWithoutAddingNew() {
        val states = (1L..7L).map { ScheduledCard(it, CardStatus.LEARNING) } +
            ScheduledCard(8, CardStatus.NEW) + ScheduledCard(9, CardStatus.NEW) +
            ScheduledCard(10, CardStatus.REVIEW_WAITING, nextReviewAt = 1) + ScheduledCard(11, CardStatus.MASTERED)
        val order = orderedPhraseMatchingFillers(states, setOf(1, 2, 3), setOf(2, 8),
            mapOf(4L to 50L, 5L to 10L, 6L to 20L), setOf(7))
        assertEquals(listOf(2L, 1L, 3L, 5L, 6L, 4L, 7L, 10L, 11L), order)
        assertEquals(listOf(8L, 9L), orderedPhraseMatchingFillers(states.filter { it.status == CardStatus.NEW }, emptySet(), setOf(8), emptyMap()))
    }

    @Test fun newFillersRequireEmptyQueueIncludingDueReviewsAndExcludedWords() {
        val states = listOf(ScheduledCard(1, CardStatus.LEARNING), ScheduledCard(2), ScheduledCard(3, CardStatus.MASTERED))
        assertEquals(listOf(3L), orderedPhraseMatchingFillers(states, emptySet(), emptySet(), emptyMap()).filter { it != 1L })
        assertEquals(listOf(2L, 3L), orderedPhraseMatchingFillers(states.filter { it.cardId != 1L }, emptySet(), emptySet(), emptyMap()))
        val due = states.filter { it.cardId != 1L } + ScheduledCard(4, CardStatus.REVIEW_WAITING, nextReviewAt = 10)
        assertFalse(2L in orderedPhraseMatchingFillers(due, emptySet(), emptySet(), emptyMap(), now = 10))
    }

    @Test fun drillsExcludeLastFieldAndUnscheduledDictionariesButMayCycleQueuedWords() {
        val states = listOf(ScheduledCard(1, CardStatus.LEARNING), ScheduledCard(2, CardStatus.LEARNING),
            ScheduledCard(3, CardStatus.LEARNING), ScheduledCard(4), ScheduledCard(5, CardStatus.MASTERED))
        assertEquals(listOf(3L, 2L, 3L, 2L), postMatchingDrillIds(states, setOf(1), setOf(3), mapOf(2L to 0), 4, 0))
        assertTrue(postMatchingDrillIds(states, setOf(1, 2, 3), emptySet(), emptyMap(), 4, 0).isEmpty())
        assertTrue(postMatchingDrillIds(states, emptySet(), emptySet(), emptyMap(), 0, 0).isEmpty())
        val queue = PhraseMatchingQueue(listOf(1, 2, 3), requiredIds = listOf(1, 2), drillRemainingIds = listOf(4, 4, 5))
        assertEquals(listOf(40L, 40L), queue.remap { if (it == 5L) null else it * 10 }!!.drillRemainingIds)
        assertEquals(listOf(10L, 20L), queue.remap { if (it == 5L) null else it * 10 }!!.requiredIds)
    }

    @Test fun graduationRefillsDrillFromItsRemainingActiveCardsWithoutNewWords() {
        assertEquals(listOf(2L, 2L, 2L), remainingWordDrillIds(listOf(2L, 1L, 2L), listOf(2L)))
        assertEquals(listOf(1L, 2L), remainingWordDrillIds(listOf(1L, 2L), listOf(1L, 2L)))
        assertTrue(remainingWordDrillIds(listOf(1L, 2L), emptyList()).isEmpty())
    }

    @Test fun restoredLegacyQueueExcludesAliasesOfPreviouslyShownWords() {
        val cards = listOf(card(1, "一定"), card(2, "一定"), card(3, "猫"), card(10, "狗"))
        val pending = PhraseMatchingQueue(listOf(1, 2, 3), listOf(2, 3))
        val restored = pending.withoutShownAliases(cards)
        assertEquals(listOf(3L), restored.remainingIds)
        assertEquals(setOf(1L, 2L), restored.shownIds.toSet())
        val currentBoard = WordMatchingBoard(listOf(10), listOf(10))
        assertEquals(listOf(3L), pending.start(currentBoard, cards).remainingIds)
        assertTrue(restored.valid())
    }

    @Test fun differentCardIdsForTheSameWrittenWordArePreparedOnlyOnce() {
        val words = listOf(card(1, "一定").copy(pinyin = "yídìng"), card(2, "一定").copy(pinyin = "yīdìng"),
            card(3, "一定1")) + (4L..8L).map(::card)
        val prepared = balancedPhraseMatchingCards(words, (9L..20L).map(::card), kotlin.random.Random(0))
        assertEquals(8, prepared.size)
        assertEquals(1, prepared.count { phraseMatchingWordKey(it) == "一定" })
        assertEquals(8, words.size) // No cards were merged, edited or removed from the input.
    }

    @Test fun dynamicFillersAndTheirAliasesNeverRepeatAcrossManyAmbiguousFields() {
        val words = (1L..9L).map { card(it, meaning = "общий перевод") }
        val fillers = (100L..180L).map(::card)
        val aliases = fillers.map { it.copy(id = it.id + 1000, pinyin = "another reading") }
        val prepared = balancedPhraseMatchingCards(words, fillers, kotlin.random.Random(2))
        val all = prepared + fillers + aliases
        val byId = all.associateBy { it.id }
        var queue = PhraseMatchingQueue(prepared.map { it.id })
        val seen = mutableSetOf<String>()
        var fields = 0
        while (queue.remainingIds.isNotEmpty()) {
            val reserved = (queue.wordIds + queue.shownIds).mapNotNull(byId::get)
            val candidates = phraseMatchingCandidates(queue.remainingIds.mapNotNull(byId::get),
                unusedPhraseMatchingFillers(fillers + aliases, reserved))
            assertEquals(8, candidates.size)
            candidates.forEach { assertTrue("Repeated word: ${it.hanzi}", seen.add(phraseMatchingWordKey(it))) }
            queue = queue.start(makeWordMatchingBoard(candidates), all)
            assertTrue(queue.valid())
            fields++
            assertTrue(fields <= 10)
        }
        assertEquals(9, fields)
        assertTrue(queue.shownIds.any { it !in queue.wordIds })
    }

    @Test fun olderPendingAliasesAreConsumedWithoutChangingTheirCardsAndUsedFillersRemap() {
        val words = listOf(card(1, "一定"), card(2, "一定"), card(3, "猫"), card(10, "狗"))
        val queue = PhraseMatchingQueue(listOf(1, 2, 3)).start(WordMatchingBoard(listOf(1, 10), listOf(10, 1)), words)
        assertEquals(listOf(3L), queue.remainingIds)
        assertEquals(setOf(1L, 2L, 10L), queue.shownIds.toSet())
        val mapped = checkNotNull(queue.remap { it + 100 })
        assertEquals(listOf(103L), mapped.remainingIds)
        assertEquals(setOf(101L, 102L, 110L), mapped.shownIds.toSet())
        assertTrue(mapped.valid())
    }

    @Test fun tenPhraseWordsAndSixFillersAreMixedEvenlyIntoTwoFullFields() {
        val words = (1L..10L).map(::card)
        val fillers = (11L..20L).map(::card)
        val first = balancedPhraseMatchingCards(words, fillers, kotlin.random.Random(1))
        assertEquals(16, first.size)
        assertEquals((1L..16L).toSet(), first.map { it.id }.toSet())
        first.chunked(8).forEach { field ->
            assertEquals(8, field.size)
            assertEquals(5, field.count { it.id <= 10 })
            assertEquals(3, field.count { it.id > 10 })
        }
        val second = balancedPhraseMatchingCards(words, fillers, kotlin.random.Random(2))
        assertNotEquals(first.map { it.id }, second.map { it.id })
    }

    @Test fun preparationAddsOnlyMissingUniqueCompatibleFillersInPriorityOrder() {
        val words = (1L..6L).map(::card)
        val prepared = balancedPhraseMatchingCards(words,
            listOf(card(1), card(7, meaning = "значение1"), card(8), card(9)), kotlin.random.Random(3))
        assertEquals((1L..6L).toSet() + setOf(8L, 9L), prepared.map { it.id }.toSet())
        assertEquals(8, prepared.size)
        assertEquals(15, balancedPhraseMatchingCards((1L..14L).map(::card), listOf(card(15))).size)
    }
    @Test fun lastFieldFillsToSevenFromLocalThenGlobalWithoutRepeatingPhraseWords() {
        val phraseIds = (1L..10L).toList()
        val active = (1L..20L).map { ScheduledCard(it, CardStatus.LEARNING) } +
            ScheduledCard(21, CardStatus.NEW) + ScheduledCard(22, CardStatus.REVIEW_WAITING)
        val ids = phraseMatchingFillerIds(active, phraseIds, setOf(13L, 14L), listOf(11L, 13L))
        assertEquals(listOf(13L, 14L, 11L), ids.take(3))
        assertFalse(ids.any { it in phraseIds || it == 21L || it == 22L })
        val required = listOf(card(9), card(10))
        val chosen = phraseMatchingCandidates(required, ids.map { card(it) })
        assertEquals(listOf(9L, 10L, 13L, 14L, 11L, 12L, 15L, 16L), chosen.map { it.id })
        assertEquals(8, chosen.size)
    }

    @Test fun tooFewUnambiguousActiveCardsDoesNotInventOrDuplicatePairs() {
        val selected = phraseMatchingCandidates(listOf(card(1)), listOf(card(2), card(2), card(3, meaning = "значение2")))
        assertEquals(listOf(1L, 2L), selected.map { it.id })
    }
    @Test fun completedFillerRemainsOnBoardAfterLeavingActiveStack() {
        val cards = (1L..7L).map(::card)
        val board = makeWordMatchingBoard(cards).answer(4, 4)
        val content = phraseMatchingContent(cards.take(3), cards, emptyList(), listOf(5L, 6L, 7L), board)
        assertEquals(cards.map { it.id }.toSet(), content.map { it.id }.toSet())
        assertTrue(4L in content.map { it.id })
        val next = phraseMatchingContent(cards.take(3), cards, listOf(1L, 2L, 3L), listOf(5L, 6L, 7L), null)
        assertFalse(4L in next.map { it.id })
    }
    private fun card(id: Long, word: String = ('一'.code + id.toInt()).toChar().toString(), meaning: String = "значение$id") = HanziCard(id, word, "test", meaning)
    @Test fun requiredWordsAndDistractorsAreCoveredOnceAcrossFields() {
        val cards = (1L..13L).map(::card)
        var queue = PhraseMatchingQueue(cards.map { it.id })
        val seen = mutableListOf<Long>()
        while (queue.remainingIds.isNotEmpty()) {
            val candidates = phraseMatchingCandidates(queue.remainingIds.map { id -> cards.single { it.id == id } }, emptyList())
            seen += candidates.map { it.id }
            queue = queue.start(makeWordMatchingBoard(candidates))
        }
        assertEquals(cards.map { it.id }, seen)
        assertTrue(queue.valid())
    }
    @Test fun fillersNeverDisplaceRequiredCardsAndDuplicatesDoNotRepeat() {
        val needed = listOf(card(1, "猫"), card(2, "狗"), card(1, "猫"))
        val chosen = phraseMatchingCandidates(needed, (3L..12L).map(::card))
        assertEquals(8, chosen.size)
        assertEquals(listOf(1L, 2L), chosen.take(2).map { it.id })
    }
    @Test fun ambiguousWordsAreDeferredNotLost() {
        val cards = listOf(card(1, "行", "идти"), card(2, "行", "ряд"), card(3, "走", "идти"))
        var queue = PhraseMatchingQueue(cards.map { it.id })
        val seen = mutableSetOf<Long>()
        while (queue.remainingIds.isNotEmpty()) {
            val selected = phraseMatchingCandidates(cards.filter { it.id in queue.remainingIds }, emptyList())
            assertTrue(selected.isNotEmpty())
            seen += selected.map { it.id }
            queue = queue.start(makeWordMatchingBoard(selected))
        }
        assertEquals(cards.map { it.id }.toSet(), seen)
    }
    @Test fun learnedSuccessKeepsTimerLevelAndCycleButAddsRealCredit() {
        val old = ScheduledCard(1, CardStatus.REVIEW_WAITING, repeatLevel = 3, nextReviewAt = 10000,
            cycleCorrect = 0, globalCorrectStreak = 9, totalCorrect = 20, successfulReviewCycles = 4)
        val after = CardScheduler().answerPhraseMatching(old, true, 100)
        assertEquals(old.copy(totalPresentations = 1, totalCorrect = 21, globalCorrectStreak = 10), after)
        val mastered = old.copy(status = CardStatus.MASTERED, nextReviewAt = 0)
        assertEquals(CardStatus.REVIEW_WAITING, CardScheduler().answerPhraseMatching(mastered, true, 100).status)
    }
    @Test fun learnedAndMasteredMatchingErrorReopensWithStartingCredit() {
        for (status in listOf(CardStatus.REVIEW_WAITING, CardStatus.MASTERED)) {
            val old = ScheduledCard(1, status, globalCorrectStreak = 9, nextReviewAt = 10000, totalCorrect = 20)
            val after = CardScheduler().answerMatchingError(old, 100)
            assertEquals(CardStatus.LEARNING, after.status)
            assertEquals(3, after.cycleCorrect)
            assertEquals(0, after.globalCorrectStreak)
            assertEquals(0L, after.nextReviewAt)
            assertEquals(1, after.totalErrors)
            assertEquals(20, after.totalCorrect)
            assertEquals(4, CardScheduler().answerPhraseMatching(after, true, 101).cycleCorrect)
        }
    }
    @Test fun activeAndDueCardsUseNormalConfiguredScheduler() {
        val scheduler = CardScheduler(SchedulerConfig(correctAnswersPerCycle = 4))
        val active = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 3)
        assertEquals(scheduler.answer(active, true, 100), scheduler.answerPhraseMatching(active, true, 100))
        val due = active.copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = 99, reviewIntervalMillis = 1000)
        assertEquals(scheduler.answer(scheduler.beginCycle(due), true, 100), scheduler.answerPhraseMatching(due, true, 100))
    }
}
