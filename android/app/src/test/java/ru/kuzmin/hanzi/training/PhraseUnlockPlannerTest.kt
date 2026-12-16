package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseUnlockPlannerTest {
    private fun phrase(text: String, tokens: List<String> = emptyList()) = DictionaryPhrase(
        setId = 10, textKey = "text", number = 1, content = text, pinyin = "", translation = "", construction = "",
        exerciseData = if (tokens.isEmpty()) emptyMap() else mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "", orderingTokens = tokens)),
    )

    @Test fun distinguishesLearnedIntroducedAndActualBlockersNotDuplicateIds() {
        val planner = PhraseUnlockPlanner(listOf("我", "喝"), listOf("我"), listOf(PhraseNewCard(8, "喝"), PhraseNewCard(9, "茶")))
        assertEquals(listOf(PhraseWordState.LEARNED, PhraseWordState.INTRODUCED, PhraseWordState.BLOCKING), planner.inspect(phrase("我喝茶。")).words.map { it.state })
        assertEquals(mapOf(9L to 0), planner.priorities(listOf(phrase("我喝茶。"))))
    }

    @Test fun prioritizesWholeFirstPhraseBeforeLaterPhraseAndOtherNewCards() {
        val planner = PhraseUnlockPlanner(listOf("我"), emptyList(), listOf(PhraseNewCard(1, "水"), PhraseNewCard(2, "茶"), PhraseNewCard(3, "喝"), PhraseNewCard(4, "猫")))
        assertEquals(listOf(3L, 2L, 1L), planner.priorities(listOf(phrase("我喝茶"), phrase("我喝水"))).keys.toList())
    }

    @Test fun skipsImpossiblePhraseAndDoesNotTreatForeignWordsAsLocalCandidates() {
        val planner = PhraseUnlockPlanner(listOf("我"), emptyList(), listOf(PhraseNewCard(2, "茶"), PhraseNewCard(3, "喝")))
        assertEquals(listOf(3L, 2L), planner.priorities(listOf(phrase("我喝咖啡"), phrase("我喝茶"))).keys.toList())
        assertTrue(planner.inspect(phrase("我喝咖啡", listOf("我", "喝", "咖啡"))).unavailableWords.contains("咖啡"))
    }

    @Test fun reusesOneWordAcrossDuplicatesAndRepeatedOccurrences() {
        val planner = PhraseUnlockPlanner(listOf("我"), emptyList(), listOf(PhraseNewCard(3, "茶2"), PhraseNewCard(7, "茶")))
        assertEquals(mapOf(3L to 0), planner.priorities(listOf(phrase("我茶茶。"), phrase("“我茶茶”"))))
    }

    @Test fun alreadyReadableCompoundDoesNotRequireItsNewImportedCopy() {
        val planner = PhraseUnlockPlanner(listOf("我", "一", "个"), emptyList(), listOf(PhraseNewCard(4, "一个")))
        assertTrue(planner.priorities(listOf(phrase("我一个"))).isEmpty())
        assertTrue(planner.inspect(phrase("我一个", listOf("我", "一个"))).words.none { it.state == PhraseWordState.BLOCKING })
    }

    @Test fun keepsReturnedCardsLastAndPreservesActiveCardsQuotasAndSharedRules() {
        val scheduler = CardScheduler(SchedulerConfig(workingStackSize = 4, studyShare = 0.5))
        val active = ScheduledCard(5, status = CardStatus.LEARNING, learningOrigin = LearningOrigin.NEW)
        val review = ScheduledCard(6, status = CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = 1)
        val returned = ScheduledCard(1, enqueuedAt = 50)
        val new = ScheduledCard(8)
        val ordinary = ScheduledCard(2)
        val candidates = listOf(active, review, returned, new, ordinary, ScheduledCard(99))
        val result = scheduler.buildLocalWorkingStack(candidates, setOf(1, 2, 5, 6, 8), 100, newCardPriority = mapOf(1L to 0, 8L to 1))
        assertEquals(listOf(5L, 8L, 6L, 2L), result.map { it.cardId })
        assertEquals(active, result.first())
        assertFalse(result.any { it.cardId == 99L })
    }

    @Test fun introducedButNotLearnedWordOpensTheNextPhraseWithoutWaitingForSuccess() {
        val initial = PhraseUnlockPlanner(listOf("我"), emptyList(), listOf(PhraseNewCard(3, "喝"), PhraseNewCard(4, "茶")))
        val next = PhraseUnlockPlanner(listOf("我", "喝"), emptyList(), listOf(PhraseNewCard(4, "茶")))
        val phrases = listOf(phrase("我喝"), phrase("我喝茶"))
        assertEquals(listOf(3L, 4L), initial.priorities(phrases).keys.toList())
        assertEquals(listOf(4L), next.priorities(phrases).keys.toList())
    }

    @Test fun preparedBoundariesCanOpenPhraseEvenWhenFullCandidateGreedyPathFails() {
        val planner = PhraseUnlockPlanner(listOf("研究"), emptyList(), listOf(PhraseNewCard(1, "研究生"), PhraseNewCard(2, "生命")))
        val phrase = phrase("研究生命", listOf("研究", "生命"))
        assertEquals(mapOf(2L to 0), planner.priorities(listOf(phrase)))
        assertEquals(listOf("研究", "生命"), planner.inspect(phrase).words.map { it.word })
    }
}
