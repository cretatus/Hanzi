package ru.kuzmin.hanzi.data

import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.loadWritingCharacters

internal fun addConsolidationStorage(sql: SQLiteDatabase) {
    fun column(table: String, name: String, definition: String) {
        val exists = sql.rawQuery("PRAGMA table_info($table)", null).use { c ->
            var found = false; while (c.moveToNext()) if (c.getString(1) == name) found = true; found
        }
        if (!exists) sql.execSQL("ALTER TABLE $table ADD COLUMN $name $definition")
    }
    column("card_scheduler", "clean_cycles", "INTEGER NOT NULL DEFAULT 0")
    column("card_scheduler", "consolidation_step", "INTEGER NOT NULL DEFAULT 0")
    column("writing_progress", "full_drawing_correct", "INTEGER NOT NULL DEFAULT 0")
    sql.execSQL("""CREATE TABLE IF NOT EXISTS card_timer_history(
        card_id INTEGER NOT NULL, due_at INTEGER NOT NULL, started_at INTEGER NOT NULL,
        was_learned INTEGER NOT NULL DEFAULT 0, cancelled_at INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY(card_id,due_at,started_at), FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE)""")
    sql.execSQL("CREATE INDEX IF NOT EXISTS idx_card_timer_due ON card_timer_history(due_at)")
    sql.execSQL("CREATE INDEX IF NOT EXISTS idx_card_timer_started ON card_timer_history(started_at)")
    sql.execSQL("CREATE INDEX IF NOT EXISTS idx_review_events_card_time ON successful_review_events(card_id,happened_at)")
    sql.execSQL("CREATE INDEX IF NOT EXISTS idx_answer_errors_card_time ON training_answers(card_id,is_correct,answered_at)")
}

internal fun backfillConsolidationStorage(sql: SQLiteDatabase) {
    // Historical successes after the latest error; cumulative cycles alone are not a streak.
    sql.execSQL("""UPDATE card_scheduler SET clean_cycles=(SELECT COUNT(*) FROM successful_review_events e
        WHERE e.card_id=card_scheduler.card_id AND e.happened_at > COALESCE((SELECT MAX(a.answered_at)
        FROM training_answers a WHERE a.card_id=card_scheduler.card_id AND a.is_correct=0),-1))""")
    sql.execSQL("""UPDATE card_scheduler SET consolidation_step=1 WHERE status='LEARNING'
        AND learning_origin='REVIEW' AND clean_cycles>=3""")
    seedCurrentTimers(sql)
}

internal fun seedCurrentTimers(sql: SQLiteDatabase) {
    sql.execSQL("""INSERT OR IGNORE INTO card_timer_history(card_id,due_at,started_at)
        SELECT card_id,next_review_at,enqueued_at FROM card_scheduler WHERE status IN ('REVIEW_WAITING','LEARNING') AND next_review_at>0""")
}

internal data class StoredScheduleSummary(val first: String, val second: Int, val third: Int, val dueAt: Long, val interval: Long, val errors: Int, val repairPending: Boolean = false, val difficultUntil: Long = 0, val hadExerciseDebts: Boolean = false)

internal fun recordTimerChange(sql: SQLiteDatabase, before: StoredScheduleSummary?, card: ScheduledCard, now: Long, learned: Boolean) {
    val timed = card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > 0
    if (before != null && before.dueAt > 0 && (!timed || card.nextReviewAt != before.dueAt)) {
        sql.execSQL("UPDATE card_timer_history SET cancelled_at=? WHERE card_id=? AND due_at=? AND cancelled_at=0",
            arrayOf(now,card.cardId,before.dueAt))
    }
    // An error may end a green card's timer before its original deadline. Record
    // the effective expiry separately, without treating it as a new timer start
    // (started_at=0, was_learned=0). Ordinary rescheduling is not a review loss.
    if (before != null && card.status == CardStatus.LEARNING && card.totalErrors > before.errors &&
        (before.first == CardStatus.MASTERED.name ||
            before.first == CardStatus.REVIEW_WAITING.name && before.dueAt > now)) {
        sql.execSQL("""INSERT OR IGNORE INTO card_timer_history(card_id,due_at,started_at,was_learned)
            VALUES(?,?,0,0)""", arrayOf(card.cardId,now))
    }
    if (timed && (before == null || before.dueAt != card.nextReviewAt || before.first != card.status.name) || learned && card.status == CardStatus.MASTERED) {
        sql.execSQL("""INSERT OR IGNORE INTO card_timer_history(card_id,due_at,started_at,was_learned)
            VALUES(?,?,?,?)""", arrayOf(card.cardId,if(timed) card.nextReviewAt else 0L,now,if(learned) 1 else 0))
    }
}

internal data class ConsolidationPlan(val writing: List<String> = emptyList(), val phrases: List<DictionaryPhrase> = emptyList(),
    val availablePhrases: List<DictionaryPhrase> = emptyList()) {
    val pending get() = writing.isNotEmpty() || phrases.isNotEmpty()
}

internal class ConsolidationCache {
    @Volatile var revision = 0L
    var setId: Long? = null
    var firstHsk = 1
    var userTextsOnly = false
    var includeMainUserPhrases = false
    @Volatile var vocabularyRevision = -1L
    @Volatile var vocabulary: PhraseVocabulary? = null
    @Volatile var expiresAt = Long.MAX_VALUE
    val plans = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, ConsolidationPlan>>()
    val writingPlans = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, ConsolidationPlan>>()
    val masteries = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, CardMastery>>()
    val masteryTypes = java.util.concurrent.ConcurrentHashMap<Long, Set<ExerciseType>>()
    @Volatile var characters: Map<String, ru.kuzmin.hanzi.WritingCharacter>? = null
}

internal fun HanziDatabase.configureConsolidation(setId: Long?, firstHsk: Int, userTextsOnly: Boolean,
    includeMainUserPhrases: Boolean = false) {
    val cache = consolidationCache
    if (cache.setId != setId || cache.firstHsk != firstHsk || cache.userTextsOnly != userTextsOnly ||
        cache.includeMainUserPhrases != includeMainUserPhrases) {
        cache.setId = setId; cache.firstHsk = firstHsk; cache.userTextsOnly = userTextsOnly
        cache.includeMainUserPhrases = includeMainUserPhrases; cache.revision++
        cache.masteryTypes.clear()
    }
}

internal fun HanziDatabase.consolidationPlan(cardId: Long, includePhrases: Boolean = true): ConsolidationPlan {
    val cache = consolidationCache
    if(consolidationNow() >= cache.expiresAt) { cache.revision++;cache.expiresAt=Long.MAX_VALUE }
    val revision = cache.revision
    val plans = if(includePhrases) cache.plans else cache.writingPlans
    plans[cardId]?.takeIf { it.first == revision }?.let { return it.second }
    val card = getCardsByIds(listOf(cardId)).singleOrNull() ?: return ConsolidationPlan()
    val characters = cache.characters ?: loadWritingCharacters(consolidationContext).associateBy { it.hanzi }.also { cache.characters = it }
    val writing = card.hanzi.map(Char::toString).distinct().filter {
        it in characters && !getWritingProgress(it).fullDrawingCorrect
    }
    if (!includePhrases) return ConsolidationPlan(writing).also { plans[cardId] = revision to it }
    val sets = readableDatabase.rawQuery("SELECT id,is_read_only FROM card_sets",null).use { c ->
        buildMap { while(c.moveToNext()) put(c.getLong(0), c.getInt(1) != 0) }
    }
    val mainUserAllowed = cache.setId != null || cache.includeMainUserPhrases || isUserCardOutsideHsk(cardId)
    val related = getRelatedPhrases(cardId).map { it.phrase }.filter {
        (if (cache.setId == null) sets[it.setId] == true || mainUserAllowed
             else (sets[it.setId] == true || it.setId == cache.setId) &&
                 (!cache.userTextsOnly || sets[it.setId] == false))
    }
    var available = emptyList<DictionaryPhrase>()
    val pending = if (related.isEmpty()) emptyList() else {
        if (cache.vocabulary == null || cache.vocabularyRevision != cache.revision) {
            val words = readableDatabase.rawQuery("""SELECT c.hanzi FROM cards c WHERE c.id IN (
                SELECT card_id FROM card_scheduler WHERE status!='NEW' OR total_presentations>0)""",
                null).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
            cache.vocabulary = PhraseVocabulary(words); cache.vocabularyRevision = revision
        }
        val vocabulary = checkNotNull(cache.vocabulary)
        available = uniquePhrasesByContent(related, cache.setId)
            .filter { phraseAssemblyAvailableForCard(it, vocabulary, card) }
        val wordIds = getPhraseWordCardIds(available, vocabulary)
        val states = getScheduledCardsByIds(wordIds.values.flatten().distinct()).associateBy { it.cardId }
        val full = getFullAssemblyPhraseIds()
        val now = consolidationNow()
        states.values.filter { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now }
            .minOfOrNull { it.nextReviewAt }?.let { cache.expiresAt = minOf(cache.expiresAt,it) }
        available.filter { phrase -> phrase.id !in full || wordIds[phrase.id].isNullOrEmpty() || wordIds[phrase.id].orEmpty().any { id ->
            id != cardId && states[id]?.let { it.status == CardStatus.MASTERED ||
                it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now } != true
        } }
    }
    return ConsolidationPlan(writing,pending,available).also { cache.plans[cardId] = revision to it }
}

internal fun HanziDatabase.prepareConsolidation(card: ScheduledCard): ScheduledCard {
    val plan = consolidationPlan(card.cardId, card.cleanCycles >= 3)
    val mastery = cachedCardMastery(card.cardId)
    val pending = !mastery.complete || plan.writing.isNotEmpty()
    val step = if(pending && card.cleanCycles >= 3 && card.status == CardStatus.LEARNING &&
        card.reviewFirstPending && card.consolidationStep == 0) 1 else card.consolidationStep
    return card.copy(writingComplete = plan.writing.isEmpty(), practicePending = pending,
        masteryComplete = mastery.complete,
        consolidationStep = if(pending) step else 0)
}

internal fun HanziDatabase.answerIndividual(scheduler: CardScheduler, card: ScheduledCard, correct: Boolean,
    now: Long, type: ExerciseType, credit: Int = 1): ScheduledCard {
    val before = cachedCardMastery(card.cardId)
    val after = cardMastery(card.cardId, type to correct)
    val prepared = prepareConsolidation(card).copy(masteryComplete = after.complete,
        practicePending = !after.complete || consolidationPlan(card.cardId,false).writing.isNotEmpty())
    val updated = scheduler.answerConsolidation(
        scheduler.prepareExerciseAnswer(prepared, type, correct,
            closeDebt = type !in prepared.exerciseDebts || debtCanClose(prepared.cardId, type, now)),correct,now,
        before.complete || type in before.unfinishedTypes || type == ExerciseType.WRITE_HANZI || type == ExerciseType.SENTENCE_ORDER,credit.coerceAtLeast(1))
        .copy(reviewFirstPending = false)
    return if (!correct && type == ExerciseType.KEYBOARD_PINYIN && credit < 0 && card.status == CardStatus.LEARNING)
        updated.copy(cycleCorrect=(card.cycleCorrect+credit).coerceAtLeast(0)) else updated
}
