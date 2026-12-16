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
        scheduler.buildLocalWorkingStack(cards, own.mapTo(mutableSetOf()) { it.cardId }, now, current)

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

    @Test fun `local new and due words outrank shared active and due words`() {
        val own = local(18) + ScheduledCard(2000) + ScheduledCard(
            2001, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now,
        )
        val commonDue = ScheduledCard(500, CardStatus.REVIEW_WAITING, repeatLevel = 1)
        val result = stack(shared + commonDue + own, own, shared.take(20).mapTo(mutableSetOf()) { it.cardId })
        assertEquals(own.map { it.cardId }.toSet(), result.map { it.cardId }.toSet())
        assertEquals(0, result.first { it.cardId == 2000L }.cycleCorrect)
        assertEquals(3, result.first { it.cardId == 2001L }.cycleCorrect)
    }

    @Test fun `shared due review fills only the vacancy before shared active cards`() {
        val own = local(19)
        val due = ScheduledCard(500, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now)
        val result = stack(shared + due + own, own)
        assertEquals(own, result.take(19))
        assertEquals(due.cardId, result.last().cardId)
        assertEquals(3, result.last().cycleCorrect)
    }

    @Test fun `future timers mastered cards and shared new words never fill vacancies`() {
        val own = listOf(
            ScheduledCard(1000, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1),
            ScheduledCard(1001, CardStatus.MASTERED),
        )
        assertTrue(stack(own + ScheduledCard(1) + ScheduledCard(
            2, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1,
        ), own).isEmpty())
    }

    @Test fun `fallback retains existing shared active cards without displacing local words`() {
        val own = local(19)
        val result = stack(shared + own, own, setOf(300))
        assertEquals(own, result.take(19))
        assertEquals(300L, result.last().cardId)
    }

    @Test fun `more than a stack of local words never introduces shared cards`() {
        val own = local(47).map { it.copy(status = CardStatus.NEW) }
        assertTrue(stack(shared + own, own).all { it.cardId >= 1000 })
        assertEquals(20, stack(shared + own, own).size)
    }
}
