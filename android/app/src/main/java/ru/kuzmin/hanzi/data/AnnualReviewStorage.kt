package ru.kuzmin.hanzi.data

import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.training.ANNUAL_REVIEW_INTERVAL_MILLIS

/** Idempotent for both schema upgrades and imports of older backups. No answer history is changed. */
internal fun normalizeAnnualReviewStorage(db: SQLiteDatabase, now: Long) {
    val year=ANNUAL_REVIEW_INTERVAL_MILLIS
    val due=now+year
    db.execSQL("""UPDATE card_timer_history SET cancelled_at=? WHERE cancelled_at=0 AND due_at>?
        AND card_id IN (SELECT card_id FROM card_scheduler WHERE status='REVIEW_WAITING'
        AND review_interval_millis>?)""",arrayOf(now,due,year))
    db.execSQL("""UPDATE card_scheduler SET status='REVIEW_WAITING',review_interval_millis=?,
        next_review_at=?,enqueued_at=?,consolidation_step=0 WHERE status='MASTERED'""",arrayOf(year,due,now))
    db.execSQL("""UPDATE card_scheduler SET review_interval_millis=?,
        next_review_at=CASE WHEN status='REVIEW_WAITING' THEN MIN(next_review_at,?) ELSE next_review_at END
        WHERE review_interval_millis>?""",arrayOf(year,due,year))
    seedCurrentTimers(db)
}
