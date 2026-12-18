package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase

class ProgressOrphanPhraseInstrumentedTest {
    @Test fun orphanPhraseStatisticsCannotAttachToAnotherPhrase() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val sql = db.readableDatabase
            val phrase = sql.rawQuery("""SELECT p.id,s.name,p.text_key,p.phrase_number FROM dictionary_phrases p
                JOIN card_sets s ON s.id=p.set_id WHERE s.is_read_only=1 LIMIT 1""", null).use {
                check(it.moveToFirst())
                listOf(it.getLong(0), it.getString(1), it.getString(2), it.getInt(3))
            }
            val id = phrase[0] as Long
            val fakeId = 9000000000L
            val snapshot = JSONObject(baseline)
            val keys = snapshot.getJSONObject("system_phrase_keys")
            keys.remove(id.toString())
            keys.put(fakeId.toString(), JSONObject().put("set_name", phrase[1]).put("text_key", phrase[2]).put("number", phrase[3]))
            val tables = snapshot.getJSONObject("tables")
            val oldRows = tables.getJSONArray("phrase_presentations")
            val rows = JSONArray()
            for (i in 0 until oldRows.length()) if (oldRows.getJSONObject(i).getLong("phrase_id") != id) rows.put(oldRows.getJSONObject(i))
            rows.put(JSONObject().put("phrase_id", fakeId).put("presentation_count", 7).put("last_presented_at", 123))
            rows.put(JSONObject().put("phrase_id", id).put("presentation_count", 999).put("last_presented_at", 456))
            tables.put("phrase_presentations", rows)
            db.importProgressSnapshot(snapshot.toString())
            sql.rawQuery("SELECT presentation_count FROM phrase_presentations WHERE phrase_id=?", arrayOf(id.toString())).use {
                assertTrue(it.moveToFirst())
                assertEquals(7, it.getInt(0))
            }
            val exported = JSONObject(db.exportProgressSnapshot()).getJSONObject("tables").getJSONArray("phrase_presentations")
            assertEquals(1, (0 until exported.length()).count { exported.getJSONObject(it).getLong("phrase_id") == id })
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
