package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import java.security.MessageDigest

class Hsk56ReviewInstrumentedTest {
    private val scope = setOf("HSK-5", "HSK-6")

    @Test fun allReviewedEntriesMatchExactDictionaryWordAndReading() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = HanziDatabase(context)
        try {
            val sets = db.getSets().filter { it.name in scope }
            assertEquals(mapOf("HSK-5" to 1600, "HSK-6" to 1800), sets.associate { it.name to db.getCards(it.id).size })
            val bySet = sets.associate { it.name to db.getCards(it.id) }
            val entries = JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("hsk56_russian_review.json").bufferedReader().use { it.readText() })
                .getJSONArray("corrections")
            assertEquals(468, entries.length())
            val keys = mutableSetOf<Triple<String, String, String>>()
            for (index in 0 until entries.length()) {
                val entry = entries.getJSONObject(index)
                val key = Triple(entry.getString("set"), entry.getString("hanzi"), entry.getString("pinyin"))
                assertTrue("Duplicate correction $key", keys.add(key))
                val card = bySet.getValue(key.first).single { it.hanzi == key.second && it.pinyin == key.third }
                assertEquals("Wrong translation $key", entry.getString("translation"), card.translation)
            }
            val cards = bySet.values.flatten()
            fun word(hanzi: String, pinyin: String? = null) = cards.single { it.hanzi == hanzi && (pinyin == null || it.pinyin == pinyin) }
            assertEquals("сто миллионов", word("亿").translation)
            assertEquals("завязывать; привязывать", word("系", "jì").translation)
            assertEquals("xì", word("系", "xì").pinyin)
            assertEquals("выплёвывать; высказывать", word("吐", "tǔ").translation)
            assertEquals("рвать; вырвать (о рвоте)", word("吐", "tù").translation)
            // Valid citation, sandhi and neutral-tone variants are not rewritten.
            assertEquals("xiàzài", word("下载").pinyin)
            assertEquals("yídàn", word("一旦").pinyin)
            assertEquals("tou", word("头").pinyin)
        } finally {
            db.close()
        }
    }

    @Test fun upgradeFrom30KeepsAllProgressAndPersonalOverrides() = checkUpgrade(30)

    @Test fun upgradeFrom29AlsoAppliesBothReviewLayersWithoutReseedingPhrases() = checkUpgrade(29)

    private fun checkUpgrade(previousCatalog: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var db = HanziDatabase(context)
        val baseline = db.exportProgressSnapshot()
        try {
            val sets = db.getSets().filter { it.name in scope }
            val cards = sets.flatMap { db.getCards(it.id) }
            val suffering = cards.single { it.hanzi == "承受" }
            val well = cards.single { it.hanzi == "井" }
            val groups = sets.flatMap { set -> db.getCards(set.id).groupBy { it.hanzi }.values.filter { it.size > 1 } }
            assertEquals(5, groups.size)
            val originalReadings = groups.flatten().associate { it.id to it.pinyin }
            val userSet = db.createSet("HSK56 preservation ${System.nanoTime()}", "")
            db.linkExistingCard(userSet, suffering.id)
            val userOnly = db.addCard(userSet, "承受", suffering.pinyin, "Мой личный перевод", "")
            val tracked = listOf(suffering.id, well.id) + originalReadings.keys
            tracked.forEach { db.recordAnswer(it, true, exerciseType = "HANZI_TO_TRANSLATION") }
            db.saveScheduledCards(db.getScheduledCardsByIds(tracked).mapIndexed { index, card ->
                if (index % 2 == 0) card.copy(status = CardStatus.LEARNING, cycleCorrect = 2, totalPresentations = 3, totalCorrect = 2, totalErrors = 1)
                else CardScheduler().scheduleManualReview(card, 8L * 86_400_000, System.currentTimeMillis())
            })
            val phrase = db.getPhrases(sets.first().id).first()
            db.recordPhrasePresentation(phrase.id)
            db.recordPhraseAnswer(phrase.id, true)
            db.recordSentenceOrderAnswer(phrase.id, true)
            val customPhrase = db.savePhrase(DictionaryPhrase(
                setId = userSet, textKey = "review-56", number = 1, content = "我承受压力。", pinyin = "",
                translation = "Я испытываю давление.", construction = "",
            ), listOf(suffering.id))
            db.recordPhraseAnswer(customPhrase, false)
            db.updateSystemCard(sets.single { it.name == "HSK-6" }.id, well.copy(translation = "Моя ручная правка", note = "Сохранить"), "My well")
            groups.forEach { senses ->
                val ordered = senses.sortedBy { it.id }
                ordered.forEach { card ->
                    db.writableDatabase.execSQL("UPDATE cards SET pinyin = ? WHERE id = ?", arrayOf<Any>(ordered.last().pinyin, card.id))
                }
            }
            db.writableDatabase.execSQL("UPDATE cards SET translation = 'медведь' WHERE id = ?", arrayOf(suffering.id))
            db.writableDatabase.execSQL("UPDATE card_translations SET translation = 'медведь' WHERE card_id = ? AND language_code = 'ru'", arrayOf(suffering.id))
            // Settle ordinary journal backfill independently of the catalogue update.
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
                "card_set_entries", "card_scheduler", "card_progress", "training_answers", "training_session",
                "dictionary_phrases", "dictionary_phrase_cards", "phrase_translations", "phrase_presentations",
                "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress", "phrase_card_training_progress",
                "writing_progress", "learning_events", "successful_review_events",
            )
            val before = tables.associateWith(::digest)
            val schedules = db.getScheduledCardsByIds(tracked)
            db.writableDatabase.execSQL("UPDATE application_settings SET value = ? WHERE key = 'system_catalog_version'", arrayOf(previousCatalog.toString()))
            db.close()
            db = HanziDatabase(context)
            assertEquals("выдерживать; переносить; нести (нагрузку)", db.getCardsByIds(listOf(suffering.id)).single().translation)
            assertEquals(originalReadings, db.getCardsByIds(originalReadings.keys).associate { it.id to it.pinyin })
            assertEquals("Моя ручная правка", db.getCardsByIds(listOf(well.id)).single().translation)
            assertEquals("My well", db.getCardTranslation(well.id, "en"))
            assertEquals("Мой личный перевод", db.getCardsByIds(listOf(userOnly)).single().translation)
            tables.forEach { assertEquals("Changed state table $it", before.getValue(it), digest(it)) }
            val snapshot = db.exportProgressSnapshot()
            assertEquals(32, JSONObject(snapshot).getInt("system_catalog_version"))
            db.importProgressSnapshot(snapshot)
            assertEquals(schedules, db.getScheduledCardsByIds(tracked))
            assertEquals("Моя ручная правка", db.getCardsByIds(listOf(well.id)).single().translation)
            if (previousCatalog == 30) {
                db.writableDatabase.execSQL("UPDATE application_settings SET value = '0' WHERE key = 'system_catalog_version'")
                db.close()
                db = HanziDatabase(context)
                assertEquals(originalReadings, db.getCardsByIds(originalReadings.keys).associate { it.id to it.pinyin })
                assertEquals("выдерживать; переносить; нести (нагрузку)", db.getCardsByIds(listOf(suffering.id)).single().translation)
                assertEquals("Моя ручная правка", db.getCardsByIds(listOf(well.id)).single().translation)
            }
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
