package ru.kuzmin.hanzi.data

import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.training.ANNUAL_REVIEW_INTERVAL_MILLIS

/** Old consolidation blocked graduation after reaching the cycle threshold. Recover once, without an answer. */
internal fun normalizeCompletedConsolidationStorage(db: SQLiteDatabase, now: Long) {
    val settings=db.rawQuery("SELECT word_correct_answers_required,min_review_interval_millis FROM training_settings WHERE id=1",null).use {
        if(it.moveToFirst()) it.getInt(0).coerceIn(1,10) to it.getLong(1).coerceAtLeast(1L)
        else 5 to 86_400_000L
    }
    data class Completed(val id: Long,val interval: Long,val completedAt: Long,val oldDue: Long)
    // This repair also runs inside historical migrations before the debt column exists.
    val hasDebts = db.rawQuery("PRAGMA table_info(card_scheduler)",null).use { c ->
        val name = c.getColumnIndexOrThrow("name")
        var found = false
        while(c.moveToNext()) if(c.getString(name)=="exercise_debts") found = true
        found
    }
    val completed=db.rawQuery("""SELECT s.card_id,s.review_interval_millis,s.next_review_at,
        (SELECT MAX(a.answered_at) FROM training_answers a WHERE a.card_id=s.card_id AND a.is_correct=1)
        FROM card_scheduler s WHERE s.status='LEARNING' AND s.clean_cycles>=3 AND s.consolidation_step>0
        AND s.cycle_errors=0 AND s.cycle_correct>=? ${if(hasDebts) "AND s.exercise_debts=''" else ""}""",arrayOf(settings.first.toString())).use { c ->
        buildList { while(c.moveToNext()) add(Completed(c.getLong(0),
            c.getLong(1).takeIf { it>0 }?.coerceAtMost(ANNUAL_REVIEW_INTERVAL_MILLIS)
                ?: settings.second.coerceAtMost(ANNUAL_REVIEW_INTERVAL_MILLIS),
            if(c.isNull(3)) now else c.getLong(3).coerceIn(0,now),c.getLong(2))) }
    }
    completed.forEach { card ->
        // Keep the held interval. The timer starts at the actual last successful answer, not the upgrade date.
        val due=card.completedAt+card.interval
        db.execSQL("""UPDATE card_scheduler SET status='REVIEW_WAITING',cycle_correct=0,cycle_errors=0,
            review_interval_millis=?,next_review_at=?,enqueued_at=?,learning_origin='NONE',
            review_first_pending=0,consolidation_step=0,clean_cycles=clean_cycles+1,
            successful_review_cycles=successful_review_cycles+1 WHERE card_id=?""",
            arrayOf(card.interval,due,card.completedAt,card.id))
        if(card.oldDue>0 && card.oldDue!=due) db.execSQL("""UPDATE card_timer_history SET cancelled_at=?
            WHERE card_id=? AND due_at=? AND cancelled_at=0""",arrayOf(card.completedAt,card.id,card.oldDue))
        db.execSQL("""INSERT OR IGNORE INTO card_timer_history(card_id,due_at,started_at,was_learned)
            VALUES(?,?,?,1)""",arrayOf(card.id,due,card.completedAt))
        val setId=db.rawQuery("SELECT MIN(set_id) FROM card_set_entries WHERE card_id=?",arrayOf(card.id.toString())).use {
            if(it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
        if(setId!=null) db.execSQL("INSERT INTO successful_review_events(card_id,set_id,happened_at) VALUES(?,?,?)",
            arrayOf(card.id,setId,card.completedAt))
    }
}
