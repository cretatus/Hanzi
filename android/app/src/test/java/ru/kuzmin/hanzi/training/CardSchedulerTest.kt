package ru.kuzmin.hanzi.training

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSchedulerTest {
    @Test fun conflictingReviewsDoNotCausePrematureFallbackToNewWords() {
        val now=1000L
        val active=ScheduledCard(1,CardStatus.LEARNING,learningOrigin=LearningOrigin.REVIEW,repeatLevel=1)
        val reviews=(2L..12L).map { ScheduledCard(it,CardStatus.REVIEW_WAITING,repeatLevel=1,nextReviewAt=now-1,enqueuedAt=it) }
        val selected=CardScheduler(SchedulerConfig(workingStackSize=4,studyShare=0.0)).buildWorkingStack(
            listOf(active)+reviews+ScheduledCard(100),now,currentActiveIds=setOf(1),
            conflicts={ a,b -> a.cardId==1L && b.cardId in 2L..6L || b.cardId==1L && a.cardId in 2L..6L })
        assertEquals(listOf(1L,7L,8L,9L),selected.map { it.cardId })
    }
    @Test fun queuedUnfinishedReviewsDoNotDisplaceEarlierDictionaryDueWords() {
        val now=1000L
        val active=ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=4,learningOrigin=LearningOrigin.REVIEW,repeatLevel=2)
        val queued=(2L..30L).map { ScheduledCard(it,CardStatus.LEARNING,cycleCorrect=4,
            learningOrigin=LearningOrigin.REVIEW,repeatLevel=1) }
        val due=(100L..104L).map { ScheduledCard(it,CardStatus.REVIEW_WAITING,repeatLevel=2,nextReviewAt=now-1) }
        val ranks=(queued.map { it.cardId to 1 }+due.map { it.cardId to 0 }).toMap()
        val result=CardScheduler(SchedulerConfig(workingStackSize=5,studyShare=0.0)).buildWorkingStack(
            listOf(active)+queued+due,now,reviewCardPriority=ranks,currentActiveIds=setOf(1))
        assertEquals(5,result.size)
        assertEquals(active,result.first())
        assertTrue(result.drop(1).all { it.cardId>=100 })
    }

    @Test fun queuedNewAndReviewWordsRespectShareWithoutResettingTheirProgress() {
        val words=(1L..8L).map { ScheduledCard(it,CardStatus.LEARNING,cycleCorrect=4,
            learningOrigin=if(it<=4) LearningOrigin.NEW else LearningOrigin.REVIEW,repeatLevel=if(it<=4) 1 else 0) }
        val threeNew=CardScheduler(SchedulerConfig(workingStackSize=4,studyShare=0.75)).buildWorkingStack(
            words,1000,currentActiveIds=emptySet())
        assertEquals(3,threeNew.count { it.learningOrigin==LearningOrigin.NEW })
        assertTrue(threeNew.all { it.cycleCorrect==4 })
        val onlyReview=CardScheduler(SchedulerConfig(workingStackSize=4,studyShare=0.0)).buildWorkingStack(
            words,1000,currentActiveIds=emptySet())
        assertTrue(onlyReview.all { it.learningOrigin==LearningOrigin.REVIEW && it.repeatLevel==0 && it.cycleCorrect==4 })
    }

    private val hour = 60 * 60 * 1000L
    private val now = 1_000_000L
    private val config = SchedulerConfig(workingStackSize = 4, studyShare = 0.5, correctAnswersPerCycle = 3, queueLevels = 3, initialIntervalMillis = hour, minIntervalMillis = hour, maxReviewIntervalMillis = 8 * hour, reviewStartingCorrectAnswers = 0)
    private val scheduler = CardScheduler(config)

    @Test fun `each error halves the accumulated timer and it survives the repair cycle`() {
        val longer = CardScheduler(config.copy(maxReviewIntervalMillis = 128 * hour))
        var card = longer.beginCycle(ScheduledCard(9,CardStatus.REVIEW_WAITING,repeatLevel=3,
            reviewIntervalMillis=64*hour,nextReviewAt=now))
        card=longer.answer(card,false,now)
        assertEquals(32*hour,card.reviewIntervalMillis)
        card=longer.answer(card,false,now)
        assertEquals(16*hour,card.reviewIntervalMillis)
        repeat(3) { card=longer.answer(card,true,now) }
        assertEquals(CardStatus.REVIEW_WAITING,card.status)
        assertEquals(16*hour,card.reviewIntervalMillis)
        assertEquals(now+16*hour,card.nextReviewAt)
    }

    @Test fun `new cards fill an empty working stack without duplicates`() {
        val stack = scheduler.buildWorkingStack((1L..8L).map { ScheduledCard(it) }, now)
        assertEquals(4, stack.size)
        assertEquals(4, stack.map { it.cardId }.distinct().size)
        assertTrue(stack.all { it.status == CardStatus.LEARNING && it.cycleCorrect == 0 })
    }

    @Test fun `new card priority determines the order in which fresh cards enter learning`() {
        val cards = listOf(ScheduledCard(1), ScheduledCard(2), ScheduledCard(3), ScheduledCard(4))
        val prioritized = CardScheduler(SchedulerConfig(workingStackSize = 3, studyShare = 1.0))
            .buildWorkingStack(cards, now, newCardPriority = mapOf(3L to 0, 1L to 1, 2L to 2, 4L to 3))

        assertEquals(listOf(3L, 1L, 2L), prioritized.map { it.cardId })
    }

    @Test fun `conflicting cards do not enter the same working stack`() {
        val stack = CardScheduler(SchedulerConfig(workingStackSize = 3, studyShare = 1.0)).buildWorkingStack(
            listOf(ScheduledCard(1), ScheduledCard(2), ScheduledCard(3)),
            now,
            conflicts = { left, right -> setOf(left.cardId, right.cardId) == setOf(1L, 2L) },
        )

        assertEquals(2, stack.size)
        assertFalse(stack.map { it.cardId }.containsAll(listOf(1L, 2L)))
    }

    @Test fun `card returned to dictionary is served after ordinary new cards`() {
        val returned = scheduler.returnToNewQueue(
            ScheduledCard(9, CardStatus.LEARNING, cycleCorrect = 2, reviewIntervalMillis = hour),
            now,
        )
        val stack = CardScheduler(SchedulerConfig(workingStackSize = 3, studyShare = 1.0)).buildWorkingStack(
            listOf(ScheduledCard(1), ScheduledCard(2), returned),
            now,
            newCardPriority = mapOf(1L to 0, 2L to 1, 9L to 2),
        )

        assertEquals(CardStatus.NEW, returned.status)
        assertEquals(0, returned.cycleCorrect)
        assertEquals(0, returned.reviewIntervalMillis)
        assertEquals(now, returned.enqueuedAt)
        assertEquals(listOf(1L, 2L, 9L), stack.map { it.cardId })
    }

    @Test fun `manual review waits for the requested power-of-two interval`() {
        val card = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect = 2)
        val manualScheduler=CardScheduler(config.copy(maxReviewIntervalMillis=ANNUAL_REVIEW_INTERVAL_MILLIS))
        val weekly = manualScheduler.scheduleManualReview(card, 8L * 24 * hour, now)
        val monthly = manualScheduler.scheduleManualReview(card, 32L * 24 * hour, now)

        assertEquals(CardStatus.REVIEW_WAITING, weekly.status)
        assertEquals(config.queueLevels, weekly.repeatLevel)
        assertEquals(8L * 24 * hour, weekly.reviewIntervalMillis)
        assertEquals(now + 8L * 24 * hour, weekly.nextReviewAt)
        assertEquals(32L * 24 * hour, monthly.reviewIntervalMillis)
        assertEquals(now + 32L * 24 * hour, monthly.nextReviewAt)
    }

    @Test fun `future reviews are not selected and new cards are used instead`() {
        val cards = listOf(
            ScheduledCard(1, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now + 1),
            ScheduledCard(2), ScheduledCard(3), ScheduledCard(4), ScheduledCard(5),
        )
        val stack = scheduler.buildWorkingStack(cards, now)
        assertFalse(stack.any { it.cardId == 1L })
        assertEquals(setOf(2L, 3L, 4L, 5L), stack.map { it.cardId }.toSet())
    }

    @Test fun `correct and incorrect answers update counters and reset streak`() {
        val active = scheduler.beginCycle(ScheduledCard(1))
        val correct = scheduler.answer(active, true, now)
        val incorrect = scheduler.answer(correct, false, now)
        assertEquals(2, incorrect.totalPresentations)
        assertEquals(1, incorrect.totalCorrect)
        assertEquals(1, incorrect.totalErrors)
        assertEquals(0, incorrect.cycleCorrect)
        assertEquals(1, incorrect.cycleErrors)
        assertEquals(0, incorrect.globalCorrectStreak)
    }

    @Test fun `first completed cycle sends card to Q1 after initial interval`() {
        var card = scheduler.beginCycle(ScheduledCard(1))
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertEquals(1, card.repeatLevel)
        assertEquals(hour, card.reviewIntervalMillis)
        assertEquals(now + hour, card.nextReviewAt)
    }

    @Test fun `error free review advances queue and doubles interval`() {
        var card = scheduler.beginCycle(ScheduledCard(1, CardStatus.REVIEW_WAITING, 1, reviewIntervalMillis = hour, nextReviewAt = now))
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(2, card.repeatLevel)
        assertEquals(2 * hour, card.reviewIntervalMillis)
    }

    @Test fun `errors halve the interval no lower than minimum`() {
        var card = scheduler.beginCycle(ScheduledCard(1, CardStatus.REVIEW_WAITING, 3, reviewIntervalMillis = 4 * hour, nextReviewAt = now))
        card = scheduler.answer(card, false, now)
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(2, card.repeatLevel)
        assertEquals(2 * hour, card.reviewIntervalMillis)

        card = scheduler.beginCycle(card.copy(status = CardStatus.REVIEW_WAITING, reviewIntervalMillis = hour))
        repeat(2) { card = scheduler.answer(card, false, now) }
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(hour, card.reviewIntervalMillis)
    }

    @Test fun `working stack retains active cards and fills remaining places`() {
        val stack = scheduler.buildWorkingStack(listOf(ScheduledCard(1, CardStatus.LEARNING), ScheduledCard(2), ScheduledCard(3), ScheduledCard(4)), now)
        assertEquals(4, stack.size)
        assertEquals(1L, stack.first().cardId)
    }

    @Test fun `active cards retain the source from which their cycle began`() {
        assertEquals(LearningOrigin.NEW, scheduler.beginCycle(ScheduledCard(1)).learningOrigin)
        assertEquals(
            LearningOrigin.REVIEW,
            scheduler.beginCycle(ScheduledCard(2, CardStatus.REVIEW_WAITING, nextReviewAt = now)).learningOrigin,
        )
    }

    @Test fun `a freed slot restores the missing new-card quota`() {
        val stack = scheduler.buildWorkingStack(
            listOf(
                ScheduledCard(1, CardStatus.LEARNING, learningOrigin = LearningOrigin.REVIEW),
                ScheduledCard(2, CardStatus.LEARNING, learningOrigin = LearningOrigin.REVIEW),
                ScheduledCard(3, CardStatus.LEARNING, learningOrigin = LearningOrigin.REVIEW),
                ScheduledCard(4, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now),
                ScheduledCard(5),
            ),
            now,
        )

        assertEquals(4, stack.size)
        assertTrue(stack.any { it.cardId == 5L && it.learningOrigin == LearningOrigin.NEW })
        assertFalse(stack.any { it.cardId == 4L })
    }

    @Test fun `round presents every active card once and avoids previous boundary when possible`() {
        val round = scheduler.nextRound(listOf(1, 2, 3, 3), previousCardId = 1, random = Random(7))
        assertEquals(setOf(1L, 2L, 3L), round.toSet())
        assertEquals(3, round.size)
        assertFalse(round.first() == 1L)
    }

    @Test fun `weighted review selection favors Q1 but does not starve Q3`() {
        val reviews = (1L..12L).map { id -> ScheduledCard(id, CardStatus.REVIEW_WAITING, repeatLevel = ((id - 1) % 3 + 1).toInt(), nextReviewAt = now, enqueuedAt = id) }
        val stack = scheduler.buildWorkingStack(reviews, now)
        val levels = stack.map { it.repeatLevel }
        assertTrue(levels.count { it == 1 } >= levels.count { it == 2 })
        assertTrue(levels.contains(3))
    }

    @Test fun `prioritized dictionary reviews precede the shared review queue`() {
        val scheduler = CardScheduler(SchedulerConfig(workingStackSize = 2, studyShare = 0.0, queueLevels = 3))
        val reviews = listOf(
            ScheduledCard(1, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now),
            ScheduledCard(2, CardStatus.REVIEW_WAITING, repeatLevel = 3, nextReviewAt = now),
            ScheduledCard(3, CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = now),
            ScheduledCard(4, CardStatus.REVIEW_WAITING, repeatLevel = 2, nextReviewAt = now),
        )

        val stack = scheduler.buildWorkingStack(reviews, now, reviewCardPriority = mapOf(2L to 0, 4L to 0))

        assertEquals(setOf(2L, 4L), stack.map { it.cardId }.toSet())
    }

    @Test fun `mastered card is excluded from the normal working stack`() {
        val mastered = ScheduledCard(1, CardStatus.MASTERED, repeatLevel = 3, reviewIntervalMillis = 16 * hour)
        val stack = scheduler.buildWorkingStack(listOf(mastered, ScheduledCard(2)), now)
        assertEquals(listOf(2L), stack.map { it.cardId })
    }

    @Test fun `a long interval stops growing but always schedules another review`() {
        var card = scheduler.beginCycle(ScheduledCard(1, CardStatus.REVIEW_WAITING, 3, reviewIntervalMillis = 8 * hour, nextReviewAt = now, successfulReviewCycles = 3))
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertEquals(8 * hour,card.reviewIntervalMillis)
        assertEquals(now+8 * hour, card.nextReviewAt)
    }

    @Test fun `incomplete mastery prevents the infinite timer`() {
        val due = ScheduledCard(1, CardStatus.REVIEW_WAITING, 3, reviewIntervalMillis = 8 * hour,
            nextReviewAt = now, successfulReviewCycles = 3, masteryComplete = false)
        var card = scheduler.beginCycle(due)
        repeat(3) { card = scheduler.answer(card, true, now) }
        assertEquals(CardStatus.REVIEW_WAITING, card.status)
        assertTrue(card.nextReviewAt > now)
    }

    @Test fun `production timer cannot exceed a year even after many perfect cycles`() {
        val scheduler=CardScheduler()
        var state=ScheduledCard(1)
        repeat(30) {
            state=scheduler.beginCycle(state)
            while(state.status==CardStatus.LEARNING) state=scheduler.answer(state,true,now)
            assertEquals(CardStatus.REVIEW_WAITING,state.status)
            assertTrue(state.nextReviewAt in now+1..now+ANNUAL_REVIEW_INTERVAL_MILLIS)
        }
        assertEquals(ANNUAL_REVIEW_INTERVAL_MILLIS,state.reviewIntervalMillis)
    }
}
