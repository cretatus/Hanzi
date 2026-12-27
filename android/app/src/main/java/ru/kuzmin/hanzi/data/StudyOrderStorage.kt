package ru.kuzmin.hanzi.data

import android.database.sqlite.SQLiteDatabase

data class StudyDictionary(val setId: Long,val name: String,val enabled: Boolean=true)

internal fun ensureStudyOrder(sql: SQLiteDatabase) {
    sql.execSQL("""CREATE TABLE IF NOT EXISTS study_order(
        set_id INTEGER PRIMARY KEY,position INTEGER NOT NULL,enabled INTEGER NOT NULL DEFAULT 1,
        FOREIGN KEY(set_id) REFERENCES card_sets(id) ON DELETE CASCADE)""")
    sql.execSQL("DELETE FROM study_order WHERE set_id NOT IN (SELECT id FROM card_sets WHERE name NOT IN ('Extra','Общий китайский'))")
    val missing=sql.rawQuery("""SELECT id FROM card_sets WHERE name NOT IN ('Extra','Общий китайский')
        AND id NOT IN (SELECT set_id FROM study_order)
        ORDER BY CASE WHEN name IN ('HSK-1','HSK-2','HSK-3','HSK-4','HSK-5','HSK-6')
            THEN CAST(SUBSTR(name,5) AS INTEGER) ELSE 7 END,created_at,id""",null).use { c ->
        buildList { while(c.moveToNext()) add(c.getLong(0)) }
    }
    if(missing.isEmpty()) return
    val next=sql.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM study_order",null).use { it.moveToFirst();it.getInt(0) }
    missing.forEachIndexed { index,id -> sql.execSQL("INSERT INTO study_order(set_id,position,enabled) VALUES(?,?,1)",arrayOf(id,next+index)) }
}

fun HanziDatabase.getStudyOrder(): List<StudyDictionary> = readableDatabase.rawQuery("""
    SELECT o.set_id,s.name,o.enabled FROM study_order o JOIN card_sets s ON s.id=o.set_id
    ORDER BY o.position,o.set_id""".trimIndent(),null).use { c ->
    buildList { while(c.moveToNext()) add(StudyDictionary(c.getLong(0),c.getString(1),c.getInt(2)!=0)) }
}

fun HanziDatabase.saveStudyOrder(order: List<StudyDictionary>) {
    val sql=writableDatabase
    sql.beginTransaction()
    try {
        ensureStudyOrder(sql)
        val valid=getStudyOrder().associateBy { it.setId }
        val supplied=order.distinctBy { it.setId }.filter { it.setId in valid }
        val complete=supplied+valid.values.filter { old -> supplied.none { it.setId==old.setId } }
        if(complete==valid.values.toList()) { sql.setTransactionSuccessful();return }
        complete.forEachIndexed { index,row -> sql.execSQL("UPDATE study_order SET position=?,enabled=? WHERE set_id=?",
            arrayOf(index,if(row.enabled) 1 else 0,row.setId)) }
        // Moving dictionaries alone does not invalidate an in-progress session or its error queue.
        // A change of membership can leave a session containing now-disabled cards.
        if (complete.any { row -> valid[row.setId]?.enabled != row.enabled }) {
            sql.delete("training_session",null,null)
            val queue = loadDeferredDrillQueue()
            saveDeferredDrillQueue(queue.copy(pending = emptyList(), active = emptyList(), seriesIds = null, seriesTotal = null))
            sql.delete("application_settings","key='learning_user_set_id'",null)
        }
        consolidationCache.revision++
        sql.setTransactionSuccessful()
    } finally { sql.endTransaction() }
}

/** Each word has one rank, even when it belongs to several enabled dictionaries. */
internal fun HanziDatabase.curriculumCardRanks(): Map<Long,Int> = readableDatabase.rawQuery("""
    SELECT e.card_id,MIN(o.position) FROM study_order o JOIN card_set_entries e ON e.set_id=o.set_id
    JOIN cards c ON c.id=e.card_id
    WHERE o.enabled=1 AND ${studyWordSql("c")} GROUP BY e.card_id""".trimIndent(),null).use { c ->
    buildMap { while(c.moveToNext()) put(c.getLong(0),c.getInt(1)) }
}

/** Batch priority for due reviews; shared cards use their earliest enabled dictionary. */
internal fun HanziDatabase.curriculumReviewRanks(now: Long): Map<Long,Int> = readableDatabase.rawQuery("""
    SELECT s.card_id,MIN(o.position) FROM card_scheduler s
    JOIN card_set_entries e ON e.card_id=s.card_id JOIN study_order o ON o.set_id=e.set_id
    JOIN cards c ON c.id=s.card_id
    WHERE o.enabled=1 AND ${studyWordSql("c")} AND (s.status='LEARNING' OR s.status='REVIEW_WAITING' AND s.next_review_at<=?)
    GROUP BY s.card_id""".trimIndent(),arrayOf(now.toString())).use { c ->
    buildMap { while(c.moveToNext()) put(c.getLong(0),c.getInt(1)) }
}

internal fun HanziDatabase.curriculumNewCardIds(): Set<Long> = readableDatabase.rawQuery("""
    SELECT e.card_id FROM card_set_entries e JOIN cards outer_card ON outer_card.id=e.card_id WHERE ${studyWordSql("outer_card")} AND e.set_id=(
        SELECT o.set_id FROM study_order o WHERE o.enabled=1 AND EXISTS(
            SELECT 1 FROM card_set_entries x LEFT JOIN card_scheduler s ON s.card_id=x.card_id
            JOIN cards c ON c.id=x.card_id
            WHERE x.set_id=o.set_id AND ${studyWordSql("c")} AND COALESCE(s.successful_review_cycles,0)=0
                AND COALESCE(s.status,'NEW') NOT IN ('MASTERED','REVIEW_WAITING')
                AND NOT EXISTS(SELECT 1 FROM learning_events l WHERE l.card_id=x.card_id AND l.event_type='LEARNED_WORD'))
        ORDER BY o.position,o.set_id LIMIT 1)""".trimIndent(),null).use { c ->
    buildSet { while(c.moveToNext()) add(c.getLong(0)) }
}

internal fun HanziDatabase.curriculumAvailableCardIds(): Set<Long> {
    val first=curriculumNewCardIds()
    val introduced=readableDatabase.rawQuery("""SELECT DISTINCT e.card_id FROM study_order o
        JOIN card_set_entries e ON e.set_id=o.set_id JOIN card_scheduler s ON s.card_id=e.card_id
        JOIN cards card ON card.id=e.card_id
        WHERE o.enabled=1 AND ${studyWordSql("card")} AND (s.status!='NEW' OR s.total_presentations>0)""",null).use { c ->
        buildSet { while(c.moveToNext()) add(c.getLong(0)) }
    }
    return first+introduced
}
