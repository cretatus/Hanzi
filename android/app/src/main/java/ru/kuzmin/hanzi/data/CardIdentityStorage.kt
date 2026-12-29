package ru.kuzmin.hanzi.data

import android.content.ContentValues
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import ru.kuzmin.hanzi.training.decodeExerciseDebts
import ru.kuzmin.hanzi.training.encodeExerciseDebts

/** Keep old exercise keys as well: saved prepared questions must survive a reading correction. */
internal fun addPhraseExerciseReadingAlias(db: SQLiteDatabase, cardId: Long, card: HanziCard) {
    val phrases = db.rawQuery("""
        SELECT p.id, p.card_exercise_data FROM dictionary_phrases p
        JOIN dictionary_phrase_cards pc ON pc.phrase_id = p.id
        WHERE pc.card_id = ? AND p.card_exercise_data != ''
    """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1)) }
    }
    for ((id, json) in phrases) {
        val root = JSONObject(json)
        addReadingAlias(root, card)
        if (root.toString() != json) db.update("dictionary_phrases", ContentValues().apply { put("card_exercise_data", root.toString()) }, "id=?", arrayOf(id.toString()))
    }
}

private fun addReadingAlias(root: JSONObject, card: HanziCard) {
    val target = phraseImportCardKey(card)
    val aliases = root.keys().asSequence().toList().filter { key ->
        val parts = key.split('\u0000', limit = 2)
        parts.size == 2 && phraseImportHanzi(parts[0]) == phraseImportHanzi(card.hanzi) &&
            cardReadingKey(parts[1]) == cardReadingKey(card.pinyin)
    }
    if (aliases.isEmpty()) return
    val data = root.optJSONObject(target) ?: JSONObject()
    aliases.forEach { key -> root.optJSONObject(key)?.let { old ->
        old.keys().forEach { type -> if (!data.has(type)) data.put(type, old.get(type)) }
    } }
    root.put(target, data)
}

private fun repairPreparedReadingAliases(db: SQLiteDatabase) {
    val roots = mutableMapOf<Long, Pair<String, JSONObject>>()
    db.rawQuery("""SELECT p.id,p.card_exercise_data,c.id,c.hanzi,c.pinyin,c.translation
        FROM dictionary_phrases p JOIN dictionary_phrase_cards pc ON pc.phrase_id=p.id JOIN cards c ON c.id=pc.card_id
        WHERE p.card_exercise_data != ''""", null).use { cursor ->
        while (cursor.moveToNext()) {
            val (_, root) = roots.getOrPut(cursor.getLong(0)) { cursor.getString(1).let { it to JSONObject(it) } }
            addReadingAlias(root, HanziCard(cursor.getLong(2), cursor.getString(3), cursor.getString(4), cursor.getString(5)))
        }
    }
    for ((id, entry) in roots) {
        val json = entry.second.toString()
        if (json != entry.first) db.update("dictionary_phrases", ContentValues().apply { put("card_exercise_data", json) }, "id=?", arrayOf(id.toString()))
    }
}

/** Atomic upgrade/restore repair. No helpers are opened recursively during SQLiteOpenHelper.onOpen. */
internal fun mergeDuplicateCardIdentities(db: SQLiteDatabase) {
    db.beginTransaction()
    try {
        val cards = db.rawQuery("SELECT c.*, EXISTS(SELECT 1 FROM system_card_corrections s WHERE s.card_id=c.id) AS corrected FROM cards c ORDER BY c.id", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(ContentValues().also { DatabaseUtils.cursorRowToContentValues(cursor, it) }) }
        }
        val replacements = mutableMapOf<Long, Long>()
        val groups = cards.groupBy { cardHanziKey(it.getAsString("hanzi")) + "\u0000" + cardReadingKey(it.getAsString("pinyin")) }
        for (group in groups.values.filter { it.size > 1 }) {
            val survivor = group.maxWith(compareBy<ContentValues> { it.getAsInteger("is_system") }
                .thenBy { it.getAsInteger("corrected") }.thenBy { -it.getAsLong("id") })
            val keep = survivor.getAsLong("id")
            for (other in group.filter { it !== survivor }) {
                val old = other.getAsLong("id")
                mergeCardRows(db, keep, old)
                replacements[old] = keep
            }
        }
        if (replacements.isNotEmpty()) remapMergedTrainingSession(db, replacements)
        // Removing duplicate word links can leave holes; keep relative source order, not rowids.
        val phrases = db.rawQuery("SELECT DISTINCT phrase_id FROM dictionary_phrase_cards ORDER BY phrase_id", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
        for (phrase in phrases) {
            val links = db.rawQuery("SELECT card_id,position FROM dictionary_phrase_cards WHERE phrase_id=? ORDER BY position,card_id", arrayOf(phrase.toString())).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getInt(1)) }
            }
            links.forEachIndexed { position, (card, previous) ->
                if (position != previous) db.update("dictionary_phrase_cards", ContentValues().apply { put("position", position) },
                    "phrase_id=? AND card_id=?", arrayOf(phrase.toString(), card.toString()))
            }
        }
        // Existing user words are also written without spaces; system readings are changed only explicitly.
        for (card in cards.filter { it.getAsInteger("is_system") == 0 && it.getAsLong("id") !in replacements }) {
            val spelling = compactCardPinyin(card.getAsString("pinyin"))
            if (spelling != card.getAsString("pinyin")) {
                db.update("cards", ContentValues().apply { put("pinyin", spelling) }, "id=?", arrayOf(card.getAsString("id")))
            }
        }
        repairPreparedReadingAliases(db)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

private fun row(db: SQLiteDatabase, table: String, id: Long): ContentValues? =
    db.rawQuery("SELECT * FROM $table WHERE card_id=?", arrayOf(id.toString())).use { cursor ->
        if (!cursor.moveToFirst()) null else ContentValues().also { DatabaseUtils.cursorRowToContentValues(cursor, it) }
    }

private fun mergeCardRows(db: SQLiteDatabase, keep: Long, old: Long) {
    fun transfer(table: String, columns: String) {
        db.execSQL("INSERT OR IGNORE INTO $table(card_id,$columns) SELECT ?,$columns FROM $table WHERE card_id=?", arrayOf(keep, old))
    }
    transfer("card_set_entries", "set_id")
    db.execSQL("""UPDATE dictionary_phrase_cards SET position=MIN(position,
        COALESCE((SELECT other.position FROM dictionary_phrase_cards other WHERE other.card_id=? AND other.phrase_id=dictionary_phrase_cards.phrase_id),position))
        WHERE card_id=?""", arrayOf(old, keep))
    transfer("dictionary_phrase_cards", "phrase_id,position")
    transfer("card_translations", "language_code,translation")
    val schedules = listOfNotNull(row(db, "card_scheduler", keep), row(db, "card_scheduler", old))
    if (schedules.isNotEmpty()) {
        val winner = ContentValues(schedules.maxWith(compareBy<ContentValues> {
            when (it.getAsString("status")) { "MASTERED" -> 3; "REVIEW_WAITING" -> 2; "LEARNING" -> 1; else -> 0 }
        }.thenBy { it.getAsLong("successful_review_cycles") }.thenBy { it.getAsLong("repeat_level") }
            .thenBy { it.getAsLong("review_interval_millis") }.thenBy { it.getAsLong("cycle_correct") }
            .thenBy { it.getAsLong("global_correct_streak") }.thenBy { it.getAsLong("enqueued_at") }))
        winner.put("card_id", keep)
        // Very old upgrade paths reconcile cards before this column is added.
        if (schedules.any { it.containsKey("review_first_pending") }) {
            winner.put("review_first_pending", if (schedules.any { (it.getAsInteger("review_first_pending") ?: 0) != 0 }) 1 else 0)
        }
        if (schedules.any { it.containsKey("exercise_debts") }) {
            val debts = schedules.flatMap { decodeExerciseDebts(it.getAsString("exercise_debts")) }.distinct()
            winner.put("exercise_debts", encodeExerciseDebts(debts))
            if (debts.isNotEmpty()) {
                winner.put("status","LEARNING")
                winner.put("next_review_at",0L)
                winner.put("cycle_correct", schedules.filter { decodeExerciseDebts(it.getAsString("exercise_debts")).isNotEmpty() }
                    .maxOf { it.getAsInteger("cycle_correct") ?: 0 })
            }
        }
        for (field in listOf("total_presentations", "total_correct", "total_errors")) winner.put(field, schedules.sumOf { it.getAsLong(field) })
        db.insertWithOnConflict("card_scheduler", null, winner, SQLiteDatabase.CONFLICT_REPLACE)
    }
    val progress = listOfNotNull(row(db, "card_progress", keep), row(db, "card_progress", old))
    if (progress.isNotEmpty()) db.insertWithOnConflict("card_progress", null, ContentValues().apply {
        put("card_id", keep)
        put("correct_answers", progress.sumOf { it.getAsLong("correct_answers") })
        put("wrong_answers", progress.sumOf { it.getAsLong("wrong_answers") })
        put("last_practiced_at", progress.maxOf { it.getAsLong("last_practiced_at") })
        // The newest drawing outcome belongs to the merged card too.
        progress.filter { it.containsKey("last_writing_result") && it.getAsInteger("last_writing_result") >= 0 }
            .maxByOrNull { it.getAsLong("last_writing_at") }?.let { latest ->
                put("last_writing_result", latest.getAsInteger("last_writing_result"))
                put("last_writing_at", latest.getAsLong("last_writing_at"))
            }
    }, SQLiteDatabase.CONFLICT_REPLACE)
    for (table in listOf("training_answers", "successful_review_events")) {
        db.update(table, ContentValues().apply { put("card_id", keep) }, "card_id=?", arrayOf(old.toString()))
    }
    // Milestones are unique per word: keep the earliest date of each event.
    val timersExist = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='card_timer_history'",null).use { it.moveToFirst() }
    if(timersExist) {
        db.execSQL("UPDATE OR IGNORE card_timer_history SET card_id=? WHERE card_id=?",arrayOf(keep,old))
        db.delete("card_timer_history","card_id=?",arrayOf(old.toString()))
    }
    db.execSQL("""UPDATE learning_events SET happened_at=MIN(happened_at,
        COALESCE((SELECT other.happened_at FROM learning_events other WHERE other.card_id=? AND other.event_type=learning_events.event_type),happened_at))
        WHERE card_id=?""", arrayOf(old, keep))
    db.execSQL("UPDATE OR IGNORE learning_events SET card_id=? WHERE card_id=?", arrayOf(keep, old))
    val phraseStates = db.rawQuery("SELECT * FROM phrase_card_training_progress WHERE card_id=?", arrayOf(old.toString())).use { cursor ->
        buildList { while (cursor.moveToNext()) add(ContentValues().also { DatabaseUtils.cursorRowToContentValues(cursor, it) }) }
    }
    for (incoming in phraseStates) {
        val existing = db.rawQuery("SELECT * FROM phrase_card_training_progress WHERE card_id=? AND phrase_id=?", arrayOf(keep.toString(), incoming.getAsString("phrase_id"))).use { cursor ->
            if (cursor.moveToFirst()) ContentValues().also { DatabaseUtils.cursorRowToContentValues(cursor, it) } else null
        }
        val winner = ContentValues(if (existing != null && existing.getAsInteger("correct_streak") >= incoming.getAsInteger("correct_streak")) existing else incoming)
        winner.put("card_id", keep)
        winner.put("exercise_count", incoming.getAsInteger("exercise_count") + (existing?.getAsInteger("exercise_count") ?: 0))
        winner.put("last_failed_at", maxOf(incoming.getAsLong("last_failed_at"), existing?.getAsLong("last_failed_at") ?: 0))
        db.insertWithOnConflict("phrase_card_training_progress", null, winner, SQLiteDatabase.CONFLICT_REPLACE)
    }
    for (table in listOf("card_set_entries", "dictionary_phrase_cards", "card_translations", "card_scheduler", "card_progress",
        "phrase_card_training_progress", "learning_events", "system_card_corrections")) {
        db.delete(table, "card_id=?", arrayOf(old.toString()))
    }
    db.delete("cards", "id=?", arrayOf(old.toString()))
}

private fun remapMergedTrainingSession(db: SQLiteDatabase, replacements: Map<Long, Long>) {
    db.rawQuery("SELECT value FROM application_settings WHERE key=?", arrayOf(DEBT_SCENARIO_SETTINGS_KEY)).use { cursor ->
        if (cursor.moveToFirst()) db.update("application_settings",ContentValues().apply {
            put("value",remapDebtScenarios(cursor.getString(0)) { replacements[it] ?: it })
        },"key=?",arrayOf(DEBT_SCENARIO_SETTINGS_KEY))
    }
    db.rawQuery("SELECT value FROM application_settings WHERE key=?", arrayOf(DEFERRED_DRILL_KEY)).use { cursor ->
        if (cursor.moveToFirst()) {
            val queue = parseDeferredDrillQueue(cursor.getString(0))
            fun mapped(id: Long) = replacements[id] ?: id
            fun mappedItems(items: List<ru.kuzmin.hanzi.training.DeferredDrillItem>) =
                items.map { it.copy(cardId = mapped(it.cardId)) }
            val updated = queue.copy(pending = mappedItems(queue.pending).distinct(), active = mappedItems(queue.active),
                seriesIds = queue.seriesIds?.map(::mapped),
                stackFailures = queue.stackFailures.map(::mapped).distinct(),
                ordinary = queue.ordinary.map { it.copy(cardId = mapped(it.cardId)) }.distinctBy { it.cardId },
                corrections = queue.corrections.map { it.copy(cardId=mapped(it.cardId)) }.distinctBy { it.cardId })
            db.update("application_settings", ContentValues().apply { put("value", deferredDrillJson(updated)) },
                "key=?", arrayOf(DEFERRED_DRILL_KEY))
        }
    }
    db.rawQuery("SELECT round_card_ids,matching_state FROM training_session WHERE id=1", null).use { cursor ->
        if (!cursor.moveToFirst()) return
        fun ids(array: JSONArray): JSONArray = JSONArray((0 until array.length()).map { replacements[array.getLong(it)] ?: array.getLong(it) }.distinct())
        val state = cursor.getString(1).takeIf { it.isNotBlank() }?.let(::JSONObject)
        if (state != null) {
            for (key in listOf("words", "translations", "leftLayout", "rightLayout", "matched", "phraseWords", "remaining", "shown", "required", "drillRemaining", "stackIds")) {
                state.optJSONArray(key)?.let { a -> state.put(key, if (key == "drillRemaining") JSONArray((0 until a.length()).map { replacements[a.getLong(it)] ?: a.getLong(it) }) else ids(a)) }
            }
            state.optJSONArray("balanceEvents")?.let { events ->
                for (i in 0 until events.length()) {
                    val event = events.getJSONObject(i)
                    for (key in listOf("left", "right")) event.put(key, replacements[event.getLong(key)] ?: event.getLong(key))
                }
            }
            val shown = state.optJSONArray("shown")?.let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }.orEmpty()
            state.optJSONArray("remaining")?.let { a -> state.put("remaining", JSONArray((0 until a.length()).map { a.getLong(it) }.filter { it !in shown })) }
        }
        db.update("training_session", ContentValues().apply {
            put("round_card_ids", ids(JSONArray(cursor.getString(0))).toString())
            put("matching_state", state?.toString().orEmpty())
        }, "id=1", null)
    }
}
