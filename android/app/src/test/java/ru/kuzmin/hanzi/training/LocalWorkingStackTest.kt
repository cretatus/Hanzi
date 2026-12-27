package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class LocalWorkingStackTest {
    private val now = 1_000_000L
    private val scheduler = CardScheduler(SchedulerConfig(workingStackSize = 20))
    private val shared = (1L..349L).map { ScheduledCard(it, CardStatus.LEARNING) }
    private fun local(count: Int) = (1000L until 1000L + count).map {
        ScheduledCard(it, CardStatus.LEARNING, cycleCorrect = (it % 5).toInt())
    }
    private fun stack(cards: List<ScheduledCard>, own: List<ScheduledCard>, current: Set<Long> = emptySet()) =
        scheduler.buildLocalWorkingStack(cards, own.mapTo(mutableSetOf()) { it.cardId }, now, current,
            dictionaryRanks = (shared.map { it.cardId } + 500L).associateWith { 0 })

    @Test fun `nineteen unfinished local words cannot be evicted by lower shared IDs`() {
        val own = local(19)
        val result = stack(shared + own, own)
        assertEquals(20, result.size)
        assertEquals(own, result.take(19))
        assertEquals(1L, result.last().cardId)
    }

    @Test fun `shared places grow only as local cycles finish even across stack rebuilds`() {
        var own = local(20).map { it.copy(cycleCorrect = 4) }
        var current = emptySet<Long>()
        for (finished in 0..20) {
            val result = stack(shared + own, own, current)
            assertEquals(20, result.size)
            assertEquals(20 - finished, result.count { it.cardId >= 1000 })
            assertEquals(finished, result.count { it.cardId < 1000 })
            assertTrue(own.filter { it.status == CardStatus.LEARNING }.all { it in result })
            current = result.mapTo(mutableSetOf()) { it.cardId }
            if (finished < 20) own = own.mapIndexed { index, card ->
                if (index == finished) scheduler.answer(card, true, now) else card
            }
        }
    }

    @Test fun `reviews from an enabled dictionary outrank local new words`() {
        val own = local(18) + ScheduledCard(2000) + ScheduledCard(
            2001, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now,
        )
        val commonDue = ScheduledCard(500, CardStatus.REVIEW_WAITING, repeatLevel = 1)
        val result = stack(listOf(commonDue) + own, own)
        assertEquals(own.dropLast(2).map { it.cardId } + listOf(2001L,500L), result.map { it.cardId })
        assertEquals(3, result.first { it.cardId == 2001L }.cycleCorrect)
    }

    @Test fun `dictionary refill uses all four priorities and skips disabled words`() {
        fun due(id: Long) = ScheduledCard(id, CardStatus.REVIEW_WAITING, nextReviewAt = now)
        val cards = listOf(due(1), due(2), due(3), due(4), ScheduledCard(5), ScheduledCard(6), ScheduledCard(7), ScheduledCard(8))
        val ranks = mapOf(1L to 1, 2L to 0, 6L to 1, 7L to 0)
        val local = setOf(3L, 5L)
        val result = CardScheduler(SchedulerConfig(workingStackSize = 6))
            .buildLocalWorkingStack(cards, local, now, dictionaryRanks = ranks)
        assertEquals(listOf(3L, 2L, 1L, 5L, 7L, 6L), result.map { it.cardId })
        assertEquals(listOf(3, 3, 3, 0, 0, 0), result.map { it.cycleCorrect })
        assertEquals(listOf(2L, 1L, 5L, 7L, 6L), postMatchingDrillIds(cards, setOf(3L), local, ranks, 5, now))
    }

    @Test fun `global vacancies keep the ratio and choose each category by dictionary rank`() {
        val cards = listOf(ScheduledCard(1), ScheduledCard(2, enqueuedAt = 10),
            ScheduledCard(3, CardStatus.REVIEW_WAITING, nextReviewAt = now),
            ScheduledCard(4, CardStatus.REVIEW_WAITING, nextReviewAt = now))
        val ranks = mapOf(1L to 1, 2L to 0, 3L to 1, 4L to 0)
        val result = CardScheduler(SchedulerConfig(workingStackSize = 2, studyShare = 0.5))
            .buildWorkingStack(cards, now, reviewCardPriority = ranks, newDictionaryRanks = ranks)
        assertEquals(listOf(2L, 4L), result.map { it.cardId })
    }

    @Test fun `shared review queue uses its timestamps for the last vacancy`() {
        val own = local(19)
        val due = ScheduledCard(500, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now)
        val result = stack(shared.map { it.copy(enqueuedAt = 1) } + due + own, own)
        assertEquals(own, result.take(19))
        assertEquals(due.cardId, result.last().cardId)
        assertEquals(3, result.last().cycleCorrect)
    }

    @Test fun `enabled shared new words fill vacancies ahead of no other eligible cards`() {
        val own = listOf(
            ScheduledCard(1000, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1),
            ScheduledCard(1001, CardStatus.MASTERED),
        )
        assertEquals(listOf(1L), stack(own + ScheduledCard(1) + ScheduledCard(999) + ScheduledCard(
            2, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1,
        ), own).map { it.cardId })
    }

    @Test fun `fallback retains existing shared active cards without displacing local words`() {
        val own = local(19)
        val result = stack(shared + own, own, setOf(300))
        assertEquals(own, result.take(19))
        assertEquals(300L, result.last().cardId)
    }

    @Test fun `shared reviews fill vacancies before any local new words`() {
        val own = local(47).map { it.copy(status = CardStatus.NEW) }
        assertEquals((1L..20L).toList(), stack(shared + own, own).map { it.cardId })
    }
}
