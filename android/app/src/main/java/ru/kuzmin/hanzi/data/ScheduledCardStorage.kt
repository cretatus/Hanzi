package ru.kuzmin.hanzi.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.training.*

// Legacy numeric cards remain stored, but are not scheduled for study.
internal fun studyWordSql(alias: String) = "(trim($alias.hanzi) = '' OR trim($alias.hanzi) GLOB '*[^0-9０-９]*')"

private fun scheduleColumns(alias: String): String = listOf(
    "card_id", "status", "repeat_level", "cycle_correct", "cycle_errors", "global_correct_streak",
    "review_interval_millis", "next_review_at", "successful_review_cycles", "total_presentations", "total_correct",
    "total_errors", "enqueued_at", "learning_origin", "review_first_pending", "clean_cycles", "consolidation_step",
    "difficult_until", "repair_pending", "exercise_debts"
).joinToString(", ") { "$alias.$it" }

private fun Cursor.readScheduledCard(): ScheduledCard = ScheduledCard(
    cardId = getLong(0), status = CardStatus.valueOf(getString(1)),
    repeatLevel = getInt(2), cycleCorrect = getInt(3), cycleErrors = getInt(4),
    globalCorrectStreak = getInt(5), reviewIntervalMillis = getLong(6),
    nextReviewAt = getLong(7), successfulReviewCycles = getInt(8),
    totalPresentations = getInt(9), totalCorrect = getInt(10),
    totalErrors = getInt(11), enqueuedAt = getLong(12),
    learningOrigin = LearningOrigin.valueOf(getString(13)), reviewFirstPending = getInt(14) != 0,
    cleanCycles = getInt(15), consolidationStep = getInt(16), difficultUntil = getLong(17), repairPending = getInt(18) != 0,
    exerciseDebts = decodeExerciseDebts(getString(19)),
)

/** Global, read-only lists: a due difficult card remains listed until admitted to a stack. */
internal fun HanziDatabase.readTrainingReviewList(difficult: Boolean): List<ScheduledCard> = readableDatabase.rawQuery("""
    SELECT ${scheduleColumns("s")} FROM card_scheduler s JOIN cards c ON c.id=s.card_id
    WHERE ${if (difficult) "s.difficult_until > 0" else "s.exercise_debts != ''"}
    ORDER BY ${if (difficult) "s.difficult_until, s.card_id" else "s.enqueued_at, s.card_id"}
""".trimIndent(), null).use { cursor ->
    buildList { while (cursor.moveToNext()) add(cursor.readScheduledCard()) }
}

internal fun HanziDatabase.readScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
    SELECT ${scheduleColumns("s")}
    FROM card_scheduler s
    JOIN card_set_entries e ON e.card_id = s.card_id
    WHERE e.set_id = ?
""".trimIndent(), arrayOf(setId.toString())).use { cursor ->
    buildList {
        while (cursor.moveToNext()) add(cursor.readScheduledCard())
    }
}

/** Scheduler state for an arbitrary phrase's linked cards, across dictionaries. */
internal fun HanziDatabase.readScheduledCardsByIds(cardIds: Collection<Long>): List<ScheduledCard> {
    if (cardIds.isEmpty()) return emptyList()
    val ids = cardIds.distinct()
    if(ids.size>900) return ids.chunked(900).flatMap { getScheduledCardsByIds(it) }
    val placeholders = ids.joinToString(",") { "?" }
    return readableDatabase.rawQuery("""
        SELECT ${scheduleColumns("s")}
        FROM card_scheduler s
        WHERE s.card_id IN ($placeholders)
    """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.readScheduledCard()) }
    }
}

@Suppress("UNUSED_PARAMETER")
internal fun HanziDatabase.readScheduledTrainingCards(firstHskLevel: Int, learningUserSetId: Long? = null): List<ScheduledCard> =
    getScheduledCardsByIds(curriculumAvailableCardIds())

internal fun HanziDatabase.curriculumUnstudiedCards(): List<ScheduledCard> = readableDatabase.rawQuery("""
    SELECT DISTINCT ${scheduleColumns("s")} FROM card_scheduler s
    JOIN card_set_entries e ON e.card_id=s.card_id JOIN study_order o ON o.set_id=e.set_id
    JOIN cards c ON c.id=s.card_id
    WHERE o.enabled=1 AND s.status='NEW' AND ${studyWordSql("c")}
""".trimIndent(), null).use { cursor ->
    buildList { while (cursor.moveToNext()) add(cursor.readScheduledCard()) }
}

/** Scheduler states available to a transient dictionary-specific stack. */
internal fun HanziDatabase.readLocalScheduledTrainingCards(setId: Long, includeLearned: Boolean = false): List<ScheduledCard> = readableDatabase.rawQuery("""
    SELECT DISTINCT ${scheduleColumns("sch")}
    FROM card_scheduler sch
    JOIN card_set_entries e ON e.card_id = sch.card_id
    JOIN cards c ON c.id=sch.card_id
    WHERE ${studyWordSql("c")} AND (e.set_id = ?
       OR sch.status = 'LEARNING'
       OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at <= ?)
       OR (CAST(? AS INTEGER) = 1 AND sch.status != 'NEW'))
    ORDER BY sch.card_id
""".trimIndent(), arrayOf(setId.toString(), consolidationNow().toString(), if (includeLearned) "1" else "0")).use { cursor ->
    buildList {
        while (cursor.moveToNext()) add(cursor.readScheduledCard())
    }
}

internal fun HanziDatabase.readPhraseTrainingScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
    SELECT DISTINCT ${scheduleColumns("sch")}
    FROM card_scheduler sch
    JOIN card_set_entries entry ON entry.card_id = sch.card_id AND entry.set_id = ?
    JOIN dictionary_phrase_cards phrase_card ON phrase_card.card_id = sch.card_id
    JOIN dictionary_phrases phrase ON phrase.id = phrase_card.phrase_id
    JOIN cards c ON c.id=sch.card_id
    WHERE ${studyWordSql("c")}
    ORDER BY sch.card_id
""".trimIndent(), arrayOf(setId.toString())).use { cursor ->
    buildList { while (cursor.moveToNext()) add(cursor.readScheduledCard()) }
}

internal fun HanziDatabase.writeScheduledCards(cards: Collection<ScheduledCard>) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        var originalScenarios: DebtScenarios? = null
        var scenarios: DebtScenarios? = null
        cards.forEach { incoming ->
            val card = incoming.withAnnualReview(consolidationNow())
            val previous = db.rawQuery(
                "SELECT status, successful_review_cycles, total_presentations, next_review_at, review_interval_millis, total_errors, repair_pending, difficult_until, exercise_debts FROM card_scheduler WHERE card_id = ?",
                arrayOf(card.cardId.toString()),
            ).use { cursor ->
                if (cursor.moveToFirst()) StoredScheduleSummary(cursor.getString(0), cursor.getInt(1), cursor.getInt(2), cursor.getLong(3), cursor.getLong(4), cursor.getInt(5), cursor.getInt(6)!=0, cursor.getLong(7), cursor.getString(8).isNotBlank()) else null
            }
            val now = consolidationNow()
            if (card.difficultUntil > 0 && previous?.difficultUntil != card.difficultUntil) {
                getCardsByIds(listOf(card.cardId)).firstOrNull()?.let {
                    saveStudyValue("cycle-advanced-reset:" + rotationAnchorKey(it), now.toString())
                }
            }
            if (card.exerciseDebts.isNotEmpty() || previous?.hadExerciseDebts == true) {
                if (scenarios == null) {
                    originalScenarios = loadDebtScenarios()
                    scenarios = originalScenarios
                }
                scenarios = checkNotNull(scenarios).sync(card, card.totalErrors > (previous?.errors ?: 0),
                    guidedAfterError = studyValue("guided-after-error") != "0", failedAt = now)
            }
            if (previous?.first == CardStatus.NEW.name && card.status == CardStatus.LEARNING) {
                // A returned card can enter the stack again, but is not a
                // new word for the learner a second time.
                db.insertWithOnConflict(
                    "learning_events", null,
                    valuesOf("card_id" to card.cardId, "event_type" to "NEW_WORD", "happened_at" to now),
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
            }
            val answeredNow = card.totalPresentations > (previous?.third ?: 0) ||
                previous?.hadExerciseDebts == true && card.exerciseDebts.isEmpty()
            val completedAnswer = previous?.first == CardStatus.LEARNING.name &&
                answeredNow &&
                (card.status == CardStatus.MASTERED || card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now)
            if ((previous?.second ?: 0) == 0 && card.successfulReviewCycles > 0 || completedAnswer) {
                // Manual 8/32-day deferral leaves this counter at zero,
                // so it is intentionally excluded from learned words.
                db.insertWithOnConflict(
                    "learning_events", null,
                    valuesOf("card_id" to card.cardId, "event_type" to "LEARNED_WORD", "happened_at" to now),
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
            }
            if (previous != null && answeredNow &&
                (previous.first == CardStatus.LEARNING.name || previous.first == CardStatus.NEW.name) &&
                (card.status == CardStatus.MASTERED || card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now))
                enqueueFirstLearningWriting(card.cardId)
            val completedCycles = (card.successfulReviewCycles - (previous?.second ?: 0)).coerceAtLeast(0)
            recordTimerChange(db,previous,card,now,completedAnswer)
            if (previous == null || previous.first != card.status.name || previous.third == 0 && card.totalPresentations > 0) consolidationCache.revision++
            if (completedCycles > 0) {
                val setId = db.rawQuery(
                    "SELECT set_id FROM card_set_entries WHERE card_id = ? LIMIT 1",
                    arrayOf(card.cardId.toString()),
                ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
                if (setId != null) repeat(completedCycles) {
                    db.insert("successful_review_events", null, valuesOf(
                        "card_id" to card.cardId, "set_id" to setId, "happened_at" to now,
                    ))
                }
            }
            db.insertWithOnConflict("card_scheduler", null, valuesOf(
                "card_id" to card.cardId, "status" to card.status.name, "repeat_level" to card.repeatLevel,
                "cycle_correct" to card.cycleCorrect, "cycle_errors" to card.cycleErrors,
                "global_correct_streak" to card.globalCorrectStreak, "review_interval_millis" to card.reviewIntervalMillis,
                "next_review_at" to card.nextReviewAt, "successful_review_cycles" to card.successfulReviewCycles,
                "total_presentations" to card.totalPresentations, "total_correct" to card.totalCorrect,
                "total_errors" to card.totalErrors, "enqueued_at" to card.enqueuedAt,
                "learning_origin" to card.learningOrigin.name,
                "review_first_pending" to if (card.reviewFirstPending) 1 else 0,
                "clean_cycles" to card.cleanCycles, "consolidation_step" to card.consolidationStep,
                "difficult_until" to card.difficultUntil,
                "exercise_debts" to encodeExerciseDebts(card.exerciseDebts),
                "repair_pending" to if (card.status == CardStatus.LEARNING && card.difficultUntil == 0L && (card.repairPending || previous?.repairPending == true || (previous != null && card.totalErrors > previous.errors && card.cycleErrors >= 2))) 1 else 0,
            ), SQLiteDatabase.CONFLICT_REPLACE)
        }
        scenarios?.takeIf { it != originalScenarios }?.let { saveDebtScenarios(it) }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}
