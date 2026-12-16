package ru.kuzmin.hanzi

import android.content.ContextWrapper
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.system.measureNanoTime
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase

class TrainingScheduleQueryInstrumentedTest {
    @Test fun scheduleMembershipIsPreservedWithoutRepeatedHistoryScans() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "schedule-query-${System.nanoTime()}").apply { mkdirs() }
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        })
        try {
            val own = db.createSet("Schedule query own", "")
            val other = db.createSet("Schedule query other", "")
            val sql = db.writableDatabase
            val ids = mutableListOf<Long>()
            val statuses = listOf("LEARNING", "REVIEW_WAITING", "MASTERED", "NEW")
            sql.beginTransaction()
            try {
                repeat(1000) { i ->
                    val id = db.addCard(if (i % 3 == 0) own else other, "query$i", "test$i", "value$i", "")
                    ids += id
                    sql.execSQL("UPDATE card_scheduler SET status=? WHERE card_id=?", arrayOf(statuses[i % 4], id))
                }
                sql.compileStatement("INSERT INTO training_answers(card_id,set_id,is_correct,exercise_type,answered_at,attempt_key) VALUES(?,?,?,?,?,?)").use { insert ->
                    repeat(20000) { i ->
                        insert.bindLong(1, ids[(i * 17) % ids.size])
                        insert.bindLong(2, other)
                        insert.bindLong(3, if (i % 7 == 0) 0 else 1)
                        insert.bindString(4, if (i % 11 == 0) "WORD_MATCH" else "HANZI_TO_TRANSLATION")
                        insert.bindLong(5, i.toLong())
                        insert.bindString(6, if (i % 17 == 0) "voluntary-review:$i" else "")
                        insert.executeInsert()
                    }
                }
                sql.setTransactionSuccessful()
            } finally { sql.endTransaction() }
            val oldQuery = """
                SELECT DISTINCT sch.card_id FROM card_scheduler sch
                JOIN card_set_entries e ON e.card_id=sch.card_id JOIN card_sets s ON s.id=e.set_id
                WHERE (s.name GLOB 'HSK-[0-9]*' AND CAST(SUBSTR(s.name,5) AS INTEGER)>=?) OR s.id=?
                    OR sch.card_id IN (SELECT a.card_id FROM training_answers a
                        WHERE (a.exercise_type IN ('WORD_MATCH','WORD_PINYIN_MATCH') OR a.attempt_key LIKE 'voluntary-review:%')
                            AND a.is_correct=0 AND sch.status IN ('LEARNING','REVIEW_WAITING'))
                ORDER BY sch.card_id
            """.trimIndent()
            var baseline = emptyList<Long>()
            val before = measureNanoTime {
                baseline = sql.rawQuery(oldQuery, arrayOf("7", own.toString())).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                }
            }
            var actual = emptyList<Long>()
            val after = measureNanoTime { actual = db.getScheduledTrainingCards(7, own).map { it.cardId } }
            assertEquals(baseline, actual)
            assertEquals(actual.distinct(), actual)
            assertTrue(db.getSetCardIds(own).all { it in actual })
            assertTrue(actual.any { it !in db.getSetCardIds(own) })
            Log.i("TrainingScheduleBenchmark", "cards=1000 answers=20000 rows=${actual.size} oldMs=${before / 1_000_000} newMs=${after / 1_000_000}")
            val historyTime = measureNanoTime {
                val history = db.getReviewExerciseHistory(ids.take(20))
                assertTrue(history.isNotEmpty())
                assertTrue(history.keys.all { it in ids.take(20) })
                assertTrue(history.values.flatten().none { it.exerciseType in setOf("WORD_MATCH", "WORD_PINYIN_MATCH") })
            }
            Log.i("TrainingScheduleBenchmark", "firstReviewBatchCards=20 historyMs=${historyTime / 1_000_000}")
        } finally { db.close(); directory.deleteRecursively() }
    }
}
