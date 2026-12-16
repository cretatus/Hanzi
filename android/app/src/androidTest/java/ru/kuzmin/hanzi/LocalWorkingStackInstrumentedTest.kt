package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.training.CardScheduler
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.SchedulerConfig

class LocalWorkingStackInstrumentedTest {
    @Test fun dictionaryQueryAndRebuildKeepEveryUnfinishedLocalWord() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val hsk1 = db.getSets().first { it.name == "HSK-1" }
            val hsk2 = db.getSets().first { it.name == "HSK-2" }
            val own = db.getCards(hsk2.id).take(47)
            val setId = db.createSet("Local stack regression ${System.nanoTime()}", "")
            own.forEach { db.linkExistingCard(setId, it.id) }
            val ownIds = own.mapTo(mutableSetOf()) { it.id }
            val activeIds = own.take(19).mapTo(mutableSetOf()) { it.id }
            val commonIds = db.getCards(hsk1.id).take(100).map { it.id }
            val now = System.currentTimeMillis()
            db.saveScheduledCards(db.getScheduledCardsByIds(ownIds.toList()).map {
                it.copy(
                    status = if (it.cardId in activeIds) CardStatus.LEARNING else CardStatus.REVIEW_WAITING,
                    cycleCorrect = if (it.cardId in activeIds) 4 else 0,
                    repeatLevel = 1, nextReviewAt = if (it.cardId in activeIds) 0 else now + 86_400_000,
                )
            } + db.getScheduledCardsByIds(commonIds).map { it.copy(status = CardStatus.LEARNING) })
            val scheduler = CardScheduler(SchedulerConfig(workingStackSize = 20))
            var result = scheduler.buildLocalWorkingStack(db.getLocalScheduledTrainingCards(setId), ownIds, now)
            assertEquals(20, result.size)
            assertEquals(activeIds, result.filter { it.cardId in ownIds }.mapTo(mutableSetOf()) { it.cardId })
            assertEquals(1, result.count { it.cardId !in ownIds })
            val first = result.first { it.cardId in ownIds }
            db.saveScheduledCards(listOf(scheduler.answer(first, true, now)))
            result = scheduler.buildLocalWorkingStack(
                db.getLocalScheduledTrainingCards(setId), ownIds, now, result.mapTo(mutableSetOf()) { it.cardId },
            )
            assertEquals(activeIds - first.cardId, result.filter { it.cardId in ownIds }.mapTo(mutableSetOf()) { it.cardId })
            assertEquals(2, result.count { it.cardId !in ownIds })
            val failed = result.first { it.cardId in ownIds }
            db.saveScheduledCards(listOf(scheduler.answer(failed, false, now)))
            result = scheduler.buildLocalWorkingStack(db.getLocalScheduledTrainingCards(setId), ownIds, now)
            assertEquals(18, result.count { it.cardId in ownIds })
            assertEquals(0, result.first { it.cardId == failed.cardId }.cycleCorrect)
            assertEquals(47, db.getSetCardIds(setId).size)
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
