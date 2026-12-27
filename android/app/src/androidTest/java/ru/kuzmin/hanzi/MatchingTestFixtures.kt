package ru.kuzmin.hanzi

import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

/** Introduced reserve for the unmatched buttons; unrelated to the exercise's target cards. */
internal fun matchingTestDecoys(db: HanziDatabase): List<Long> {
    val set=db.createSet("Matching learned reserve", "")
    val ids=(0 until 14).map { index -> db.addCard(set,(0x9E00+index).toChar().toString().repeat(2),
        "reserve${('a'.code+index).toChar()}","резерв${('а'.code+index).toChar()}","") }
    val now=System.currentTimeMillis()
    db.saveScheduledCards(ids.map { ScheduledCard(it,CardStatus.REVIEW_WAITING,
        reviewIntervalMillis=365L*86_400_000,nextReviewAt=now+365L*86_400_000) })
    return ids
}
