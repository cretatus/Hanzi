package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.ScheduledCard

internal fun HanziDatabase.pendingRepairCards(ids: Collection<Long>): List<ScheduledCard> =
    getScheduledCardsByIds(ids).filter { it.repairPending && it.difficultUntil == 0L }

internal fun HanziDatabase.finishEducationalPractice(card: ScheduledCard, now: Long): ScheduledCard {
    val settings = getTrainingSettings()
    val until = if (card.status == ru.kuzmin.hanzi.training.CardStatus.LEARNING && card.cycleErrors >= (settings?.difficultErrorLimit ?: 5))
        now + (settings?.difficultDelayHours ?: 1).coerceIn(1,24) * 3_600_000L else 0L
    writableDatabase.execSQL("UPDATE card_scheduler SET repair_pending=0,difficult_until=? WHERE card_id=?",
        arrayOf(until,card.cardId))
    return card.copy(repairPending=false,difficultUntil=until)
}
