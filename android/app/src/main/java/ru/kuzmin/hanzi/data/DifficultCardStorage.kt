package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.training.CardStatus

/** Pause at the error limit itself, rather than waiting for guided practice. */
internal fun pauseDifficultCard(before: ScheduledCard, after: ScheduledCard, now: Long, limit: Int, delayHours: Int): ScheduledCard =
    if (after.status == CardStatus.LEARNING && after.difficultUntil == 0L && after.totalErrors > before.totalErrors && after.cycleErrors >= limit)
        after.copy(difficultUntil=now+delayHours.coerceIn(1,24)*3_600_000L,cycleCorrect=0,globalCorrectStreak=0,exerciseDebts=emptyList(),repairPending=false)
    else after

internal fun HanziDatabase.pauseDifficultAfterError(before: ScheduledCard, after: ScheduledCard, now: Long): ScheduledCard {
    if (after.totalErrors <= before.totalErrors) return after
    val settings = getTrainingSettings()
    return pauseDifficultCard(before,after,now,settings?.difficultErrorLimit ?: 5,settings?.difficultDelayHours ?: 1)
}

internal fun HanziDatabase.pendingRepairCards(ids: Collection<Long>): List<ScheduledCard> =
    getScheduledCardsByIds(ids).filter { it.repairPending && it.difficultUntil == 0L }

internal fun HanziDatabase.finishEducationalPractice(card: ScheduledCard, now: Long): ScheduledCard {
    writableDatabase.execSQL("UPDATE card_scheduler SET repair_pending=0 WHERE card_id=?",arrayOf(card.cardId))
    return card.copy(repairPending=false)
}
