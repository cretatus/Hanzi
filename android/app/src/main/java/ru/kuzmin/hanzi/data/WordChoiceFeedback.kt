package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

/** Tested word and its confused distractor must commit together. */
fun <T> HanziDatabase.withAnswerTransaction(block: () -> T): T {
    val sql = writableDatabase
    sql.beginTransaction()
    try {
        val result = block()
        sql.setTransactionSuccessful()
        return result
    } finally { sql.endTransaction() }
}

fun HanziDatabase.recordConfusedChoice(cardId: Long, config: SchedulerConfig, now: Long,
    type: ExerciseType = ExerciseType.HANZI_TO_TRANSLATION): ScheduledCard? {
    val sql = writableDatabase
    sql.beginTransaction()
    try {
        val before = getScheduledCardsByIds(listOf(cardId)).singleOrNull() ?: return null
        if (before.difficultUntil > 0) { sql.setTransactionSuccessful(); return before }
        val result = confusedChoiceResult(before, config, now)
        val after = if (result != before) pauseDifficultAfterError(before,result.withExerciseFailure(type),now) else result
        if (after != before) {
            saveScheduledCards(listOf(after))
            // Separate from the tested card's exercise history: no false weakest-type assignment.
            recordAnswer(cardId, false, exerciseType = "CHOICE_CONFUSION", answeredAt = now)
        }
        sql.setTransactionSuccessful()
        return after
    } finally { sql.endTransaction() }
}
