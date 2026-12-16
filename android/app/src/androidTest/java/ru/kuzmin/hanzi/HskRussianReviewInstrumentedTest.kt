package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class HskRussianReviewInstrumentedTest {
    @Test fun reviewedGlossesMatchEveryExactReadingWithoutMergingDifferentSenses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = HanziDatabase(context)
        try {
            val cards = db.getSets().filter { it.name in setOf("HSK-2", "HSK-3", "HSK-4") }
                .flatMap { db.getCards(it.id) }
            assertEquals(1698, cards.size)
            val entries = JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("hsk234_russian_review.json").bufferedReader().use { it.readText() })
                .getJSONArray("corrections")
            assertEquals(84, entries.length())
            val keys = mutableSetOf<Pair<String, String>>()
            for (index in 0 until entries.length()) {
                val entry = entries.getJSONObject(index)
                val key = entry.getString("hanzi") to entry.getString("pinyin")
                assertTrue("Duplicate correction $key", keys.add(key))
                val matches = cards.filter { it.hanzi == key.first && it.pinyin == key.second }
                assertTrue("Unmatched correction $key", matches.isNotEmpty())
                matches.forEach { card ->
                    assertEquals("Wrong gloss for $key", entry.getString("translation"), card.translation)
                }
            }
            fun card(hanzi: String, pinyin: String) = cards.single { it.hanzi == hanzi && it.pinyin == pinyin }
            assertEquals("вид", card("种", "zhǒng").translation)
            assertEquals("сажать; выращивать", card("种", "zhòng").translation)
            assertEquals("тяжелый", card("重", "zhòng").translation)
            assertEquals("снова; повторно; слой", card("重", "chóng").translation)
            assertNotEquals(card("啊", "a").id, card("啊", "ā").id)
            assertTrue(card("千万", "qiānwàn").translation.startsWith("десять миллионов;"))
        } finally {
            db.close()
        }
    }

    @Test fun metadataOnlyUpgradeFrom29PreservesCardsPhrasesHistoriesAndLocalOverrides() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var db = HanziDatabase(context)
        val baseline = db.exportProgressSnapshot()
        try {
            val hsk = db.getSets().first { it.name == "HSK-4" }
            val original = db.getCards(hsk.id)
            val cookie = original.first { it.hanzi == "饼干" }
            val handling = original.first { it.hanzi == "办理" }
            val userSet = db.createSet("Russian review preservation ${System.nanoTime()}", "")
            db.linkExistingCard(userSet, cookie.id)
            val userOnlyId = db.addCard(userSet, "饼干", "bǐnggān", "Личный перевод", "")
            db.recordAnswer(cookie.id, true, exerciseType = "HANZI_TO_TRANSLATION")
            val homographs = db.getSets().filter { it.name in setOf("HSK-2", "HSK-3", "HSK-4") }
                .flatMap { set -> db.getCards(set.id).groupBy { it.hanzi }.values.filter { it.size > 1 } }
            assertEquals(4, homographs.size)
            val originalReadings = homographs.flatten().associate { it.id to it.pinyin }
            homographs.forEach { senses ->
                val ordered = senses.sortedBy { it.id }
                val lastReading = ordered.last().pinyin
                ordered.forEach { card ->
                    db.writableDatabase.execSQL("UPDATE cards SET pinyin = ? WHERE id = ?", arrayOf<Any>(lastReading, card.id))
                }
            }
            val scheduler = CardScheduler()
            val now = System.currentTimeMillis()
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(cookie.id, handling.id)).map {
                scheduler.scheduleManualReview(it, 8L * 86_400_000, now).copy(totalCorrect = 7, totalPresentations = 8)
            })
            val builtInPhrase = db.getPhrases(hsk.id).first()
            db.recordPhrasePresentation(builtInPhrase.id)
            db.recordPhraseAnswer(builtInPhrase.id, true)
            db.recordSentenceOrderAnswer(builtInPhrase.id, true, true)
            val customPhrase = db.savePhrase(DictionaryPhrase(
                setId = userSet, textKey = "review-preservation", number = 1, content = "我吃饼干。",
                pinyin = "wǒ chī bǐnggān", translation = "Я ем печенье.", construction = "",
            ), listOf(cookie.id))
            db.recordPhraseAnswer(customPhrase, false)
            db.updateSystemCard(hsk.id, handling.copy(translation = "Моя ручная правка", note = "Не заменять"), "My override")
            db.writableDatabase.execSQL("UPDATE cards SET translation = 'Файлы cookie' WHERE id = ?", arrayOf(cookie.id))
            db.writableDatabase.execSQL("UPDATE card_translations SET translation = 'Файлы cookie' WHERE card_id = ? AND language_code = 'ru'", arrayOf(cookie.id))

            // Settle the normal onOpen journal backfill before taking the
            // migration baseline; the fixture wrote answers directly above.
            db.close()
            db = HanziDatabase(context)
            db.getSets()

            val preserved = listOf(
                "card_set_entries", "card_progress", "card_scheduler", "training_answers", "training_session",
                "dictionary_phrases", "dictionary_phrase_cards", "phrase_translations", "phrase_presentations",
                "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress", "phrase_card_training_progress",
                "writing_progress", "learning_events", "successful_review_events",
            )
            fun dump(table: String): List<List<String?>> = db.readableDatabase.rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(List(cursor.columnCount) { if (cursor.isNull(it)) null else cursor.getString(it) })
                }
            }
            val before = preserved.associateWith(::dump)
            val trackedIds = listOf(cookie.id, handling.id) + originalReadings.keys
            val beforeSchedules = db.getScheduledCardsByIds(trackedIds)
            db.writableDatabase.execSQL("UPDATE application_settings SET value = '29' WHERE key = 'system_catalog_version'")
            db.close()
            db = HanziDatabase(context)
            // Force onOpen and the incremental catalogue migration.
            val after = db.getCards(hsk.id)
            assertEquals(original.map { it.id }.toSet(), after.map { it.id }.toSet())
            assertEquals("печенье", after.first { it.id == cookie.id }.translation)
            assertEquals("Моя ручная правка", after.first { it.id == handling.id }.translation)
            assertEquals("Не заменять", after.first { it.id == handling.id }.note)
            assertEquals("My override", db.getCardTranslation(handling.id, "en"))
            assertEquals("Личный перевод", db.getCardsByIds(listOf(userOnlyId)).single().translation)
            assertEquals(originalReadings, db.getCardsByIds(originalReadings.keys).associate { it.id to it.pinyin })
            preserved.forEach { table -> assertEquals("Changed progress table $table", before.getValue(table), dump(table)) }
            val savedOriginal = db.readableDatabase.rawQuery(
                "SELECT original_data FROM system_card_corrections WHERE card_id = ?", arrayOf(handling.id.toString()),
            ).use { cursor -> assertTrue(cursor.moveToFirst()); JSONObject(cursor.getString(0)) }
            assertEquals("оформлять; заниматься делами", savedOriginal.getString("translation"))
            val snapshot = db.exportProgressSnapshot()
            assertEquals(32, JSONObject(snapshot).getInt("system_catalog_version"))
            db.importProgressSnapshot(snapshot)
            assertEquals("печенье", db.getCardsByIds(listOf(cookie.id)).single().translation)
            assertEquals("Моя ручная правка", db.getCardsByIds(listOf(handling.id)).single().translation)
            // User rows intentionally receive fresh IDs during backup restore;
            // compare persistent system-card identities and their actual state.
            assertEquals(beforeSchedules, db.getScheduledCardsByIds(trackedIds))
            // A future full refresh must not collapse those readings again.
            db.writableDatabase.execSQL("UPDATE application_settings SET value = '0' WHERE key = 'system_catalog_version'")
            db.close()
            db = HanziDatabase(context)
            assertEquals(originalReadings, db.getCardsByIds(originalReadings.keys).associate { it.id to it.pinyin })
            assertEquals("Моя ручная правка", db.getCardsByIds(listOf(handling.id)).single().translation)
        } finally {
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
