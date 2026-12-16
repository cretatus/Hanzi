package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import java.security.MessageDigest

class HskSecondReviewInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun assertReviewed(db: HanziDatabase, overridden: Long? = null) {
        val bySet = db.getSets().filter { it.name in setOf("HSK-2", "HSK-3", "HSK-4") }
            .associate { it.name to db.getCards(it.id) }
        assertEquals(1698, bySet.values.sumOf { it.size })
        val entries = JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("hsk234_russian_review2.json").bufferedReader().use { it.readText() })
            .getJSONArray("corrections")
        assertEquals(95, entries.length())
        val keys = mutableSetOf<Triple<String, String, String>>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val key = Triple(entry.getString("set"), entry.getString("hanzi"), entry.getString("pinyin"))
            assertTrue(keys.add(key))
            val card = bySet.getValue(key.first).single { it.hanzi == key.second && it.pinyin == key.third }
            val expected = if (card.id == overridden) "Моя ручная правка" else entry.getString("translation")
            assertEquals("Wrong card translation $key", expected, card.translation)
            assertEquals("Wrong RU translation $key", expected, db.getCardTranslation(card.id, "ru"))
        }
        val cards = bySet.values.flatten()
        assertEquals("нюхать; чувствовать запах; слышать", cards.single { it.hanzi == "闻" }.translation)
        assertTrue(cards.single { it.hanzi == "做梦" }.translation.contains("видеть сон; мечтать"))
        assertTrue(cards.single { it.hanzi == "再说" }.translation.contains("сказать ещё раз"))
    }

    @Test fun all95EntriesMatchExactWordsReadingsAndRussianTranslations() {
        val db = HanziDatabase(context)
        try { assertReviewed(db) } finally { db.close() }
    }

    @Test fun upgradeFrom31PreservesProgressPhrasesOverridesAndBackup() {
        var db = HanziDatabase(context)
        val baseline = db.exportProgressSnapshot()
        try {
            val hsk = db.getSets().single { it.name == "HSK-4" }
            val cards = db.getCards(hsk.id)
            val fee = cards.single { it.hanzi == "收费" }
            val order = cards.single { it.hanzi == "顺序" }
            val userSet = db.createSet("Second review ${System.nanoTime()}", "")
            db.linkExistingCard(userSet, fee.id)
            val userOnly = db.addCard(userSet, fee.hanzi, fee.pinyin, "Личный перевод", "")
            db.recordAnswer(fee.id, true, exerciseType = "HANZI_TO_TRANSLATION")
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(fee.id, order.id)).mapIndexed { index, card ->
                if (index == 0) card.copy(status = CardStatus.LEARNING, cycleCorrect = 2, totalCorrect = 2, totalErrors = 1, totalPresentations = 3)
                else CardScheduler().scheduleManualReview(card, 8L * 86_400_000, System.currentTimeMillis())
            })
            val phrase = db.getPhrases(hsk.id).first()
            db.recordPhrasePresentation(phrase.id)
            db.recordPhraseAnswer(phrase.id, true)
            db.recordSentenceOrderAnswer(phrase.id, true, true)
            val ownPhrase = db.savePhrase(DictionaryPhrase(
                setId = userSet, textKey = "review2", number = 1, content = "这里收费。", pinyin = "",
                translation = "Здесь берут плату.", construction = "",
            ), listOf(fee.id))
            db.recordPhraseAnswer(ownPhrase, false)
            db.updateSystemCard(hsk.id, order.copy(translation = "Моя ручная правка", note = "Не заменять"), "My order")
            db.writableDatabase.execSQL("UPDATE cards SET translation = 'Зарядка' WHERE id = ?", arrayOf(fee.id))
            db.writableDatabase.execSQL("UPDATE card_translations SET translation = 'Зарядка' WHERE card_id = ? AND language_code = 'ru'", arrayOf(fee.id))
            // Settle normal onOpen backfill before measuring the catalogue migration.
            db.close()
            db = HanziDatabase(context)
            db.getSets()
            fun digest(table: String): String {
                val hash = MessageDigest.getInstance("SHA-256")
                db.readableDatabase.rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { cursor ->
                    while (cursor.moveToNext()) for (column in 0 until cursor.columnCount) {
                        val field = if (cursor.isNull(column)) "N" else "V${cursor.getString(column).length}:${cursor.getString(column)}"
                        hash.update(field.toByteArray(Charsets.UTF_8))
                    }
                }
                return hash.digest().joinToString("") { "%02x".format(it) }
            }
            val tables = listOf(
                "card_set_entries", "card_progress", "card_scheduler", "training_answers", "training_session",
                "dictionary_phrases", "dictionary_phrase_cards", "phrase_translations", "phrase_presentations",
                "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress", "phrase_card_training_progress",
                "writing_progress", "learning_events", "successful_review_events",
            )
            val before = tables.associateWith(::digest)
            val identities = db.getCards(hsk.id).associate { it.id to (it.hanzi to it.pinyin) }
            val schedules = db.getScheduledCardsByIds(listOf(fee.id, order.id))
            db.writableDatabase.execSQL("UPDATE application_settings SET value = '31' WHERE key = 'system_catalog_version'")
            db.close()
            db = HanziDatabase(context)
            assertReviewed(db, order.id)
            assertEquals(identities, db.getCards(hsk.id).associate { it.id to (it.hanzi to it.pinyin) })
            tables.forEach { assertEquals("Changed state table $it", before.getValue(it), digest(it)) }
            assertEquals("My order", db.getCardTranslation(order.id, "en"))
            assertEquals("Не заменять", db.getCardsByIds(listOf(order.id)).single().note)
            assertEquals("Личный перевод", db.getCardsByIds(listOf(userOnly)).single().translation)
            val snapshot = db.exportProgressSnapshot()
            assertEquals(32, JSONObject(snapshot).getInt("system_catalog_version"))
            db.importProgressSnapshot(snapshot)
            assertReviewed(db, order.id)
            assertEquals(schedules, db.getScheduledCardsByIds(listOf(fee.id, order.id)))
            db.writableDatabase.execSQL("UPDATE application_settings SET value = '0' WHERE key = 'system_catalog_version'")
            db.close()
            db = HanziDatabase(context)
            assertReviewed(db, order.id)
            assertEquals(schedules, db.getScheduledCardsByIds(listOf(fee.id, order.id)))
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
