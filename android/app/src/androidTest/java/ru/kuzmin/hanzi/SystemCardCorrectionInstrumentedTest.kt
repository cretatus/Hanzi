package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.training.CardScheduler

class SystemCardCorrectionInstrumentedTest {
    @Test fun exerciseImportUpdatesExistingCardsWithoutLinkingAndRejectsUnknownAtomically() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val source = db.createSet("Correction source", "")
            val current = db.createSet("Correction current", "")
            val userId = db.addCard(source, "纠正测试", "jiūzhèngcèshì", "старый перевод", "примечание")
            val system = db.getCards(db.getSets().first { it.name == "HSK-1" }.id).first()
            db.recordAnswer(userId, true)
            val schedule = db.getScheduledCardsByIds(listOf(userId, system.id))
            val beforeSource = db.getSetCardIds(source)
            val beforeCurrent = db.getSetCardIds(current)
            val rows = listOf(ru.kuzmin.hanzi.data.CardListRow("纠正测试", "jiūzhèngcèshì", "новый перевод"),
                ru.kuzmin.hanzi.data.CardListRow(system.hanzi,system.pinyin,"исправление системной"))
            db.correctExistingCardListRows(rows)
            assertEquals("новый перевод",db.getCardsByIds(listOf(userId)).single().translation)
            assertEquals("исправление системной",db.getCardsByIds(listOf(system.id)).single().translation)
            assertEquals(beforeSource,db.getSetCardIds(source))
            assertEquals(beforeCurrent,db.getSetCardIds(current))
            assertEquals(schedule,db.getScheduledCardsByIds(listOf(userId,system.id)))
            val beforeCount = sql.rawQuery("SELECT COUNT(*) FROM cards",null).use { it.moveToFirst(); it.getInt(0) }
            val failure = runCatching { db.correctExistingCardListRows(listOf(rows.first().copy(translation="не применять"),
                ru.kuzmin.hanzi.data.CardListRow("不存在的导入词", "notfound", "нет"))) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertTrue(failure!!.message!!.contains("不存在的导入词"))
            assertEquals("новый перевод",db.getCardsByIds(listOf(userId)).single().translation)
            assertEquals(beforeCount,sql.rawQuery("SELECT COUNT(*) FROM cards",null).use { it.moveToFirst(); it.getInt(0) })
            assertEquals(beforeCurrent,db.getSetCardIds(current))
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun csvExportsAllCardContentAndImportsItWithoutChangingExistingProgress() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = database.writableDatabase
        sql.beginTransaction()
        try {
            val source = database.createSet("CSV source", "")
            val target = database.createSet("CSV target", "")
            val id = database.addCard(source, "导出测试词", "dǎo chū", "перевод; с запятой, и кавычкой \"да\"",
                "Строка 1\nСтрока 2", "существительное")
            database.saveCardTranslation(id, "en", "English, translation")
            database.recordAnswer(id, true)
            val original = database.getCards(source).single()
            val schedule = database.getScheduledCardsByIds(listOf(id))
            val rows = ru.kuzmin.hanzi.data.CardListCsv.decode(database.exportCardListCsv(source))
            database.importCardListRows(target, rows)
            assertEquals(original.copy(pinyin = "dǎochū"), database.getCards(target).single())
            assertEquals(schedule, database.getScheduledCardsByIds(listOf(id)))
            // Simulate importing into a database without this word, keeping the source intact.
            val newWord = rows.single().copy(hanzi = "全新导出测试词")
            database.importCardListRows(target, listOf(newWord))
            val imported = database.getCards(target).first { it.hanzi == newWord.hanzi }
            assertEquals(original.copy(id = imported.id, hanzi = newWord.hanzi, pinyin = "dǎochū", correctAnswers = 0), imported)
            assertEquals(newWord.translationEnglish, database.getCardTranslation(imported.id, "en"))
            val system = database.getCards(database.getSets().first { it.name == "HSK-1" }.id).first()
            database.linkExistingCard(source, system.id)
            val exportedSystem = ru.kuzmin.hanzi.data.CardListCsv.decode(database.exportCardListCsv(source)).first { it.hanzi == system.hanzi }
            database.importCardListRows(target, listOf(exportedSystem.copy(translation = "Не менять")))
            assertEquals(system, database.getCards(target).first { it.id == system.id })
        } finally { sql.endTransaction(); database.close() }
    }

    @Test fun listImportOnlyCorrectsSystemTranslationWhenExplicitlyEnabledAndKeepsProgress() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = database.writableDatabase
        sql.beginTransaction()
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val original = database.getCards(hsk.id).first { it.isSystem }
            val set = database.createSet("Import correction fixture", "")
            val otherSet = database.createSet("Shared translation fixture", "")
            database.linkExistingCard(otherSet, original.id)
            database.recordAnswer(original.id, true, exerciseType = "HANZI_TO_TRANSLATION")
            val scheduler = CardScheduler()
            database.saveScheduledCards(database.getScheduledCardsByIds(listOf(original.id)).map {
                scheduler.answer(scheduler.beginCycle(it.copy(status = ru.kuzmin.hanzi.training.CardStatus.NEW)), true, System.currentTimeMillis())
            })
            val schedule = database.getScheduledCardsByIds(listOf(original.id))
            val stats = database.getCardLearningDetails(original.id).exerciseStats
            val english = database.getCardTranslation(original.id, "en")
            val count = sql.rawQuery("SELECT COUNT(*) FROM cards", null).use { it.moveToFirst(); it.getInt(0) }
            val row = Triple(" ${original.hanzi} ", original.pinyin.uppercase(), "Новый перевод импорта")
            database.importCardsLinkingExisting(set, listOf(row))
            assertEquals(original.translation, database.getCards(set).single().translation)
            assertEquals(original.id, database.getCards(set).single().id)
            database.importCardsLinkingExisting(set, listOf(row), correctTranslation = true)
            assertEquals(original.copy(translation = row.third, correctAnswers = original.correctAnswers + 1), database.getCards(set).single())
            assertEquals(row.third, database.getCards(hsk.id).first { it.id == original.id }.translation)
            assertEquals(row.third, database.getCards(otherSet).single().translation)
            assertEquals(english, database.getCardTranslation(original.id, "en"))
            assertEquals(schedule, database.getScheduledCardsByIds(listOf(original.id)))
            assertEquals(stats, database.getCardLearningDetails(original.id).exerciseStats)
            sql.rawQuery("SELECT corrected_data, original_data FROM system_card_corrections WHERE card_id=?", arrayOf(original.id.toString())).use {
                assertTrue(it.moveToFirst())
                assertEquals(row.third, JSONObject(it.getString(0)).getString("translation"))
            }
            database.importCardsLinkingExisting(set, listOf(row.copy(third = "Повторное исправление")), true)
            database.importCardsLinkingExisting(set, listOf(row.copy(third = "Не применять без галочки")))
            assertEquals("Повторное исправление", database.getCards(set).single().translation)
            assertEquals(count, sql.rawQuery("SELECT COUNT(*) FROM cards", null).use { it.moveToFirst(); it.getInt(0) })
            val user = database.addCard(set, "导入测试词", "dǎo rù cè shì cí", "Пользовательский перевод", "")
            database.importCardsLinkingExisting(otherSet, listOf(Triple("导入测试词", "dǎo rù cè shì cí", "Не менять пользовательскую")), true)
            assertEquals("Пользовательский перевод", database.getCards(otherSet).first { it.id == user }.translation)
            database.importCardsLinkingExisting(set, listOf(Triple("全新导入测试词", "test", "Новое слово")), true)
            assertEquals("Новое слово", database.getCards(set).first { it.hanzi == "全新导入测试词" }.translation)
        } finally { sql.endTransaction(); database.close() }
    }

    @Test fun correctionSurvivesReopenCatalogueRefreshAndBackupWithRemappedIds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var database = HanziDatabase(context)
        val baseline = database.exportProgressSnapshot()
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val original = database.getCards(hsk.id).first()
            val originalCount = database.getCards(hsk.id).size
            val setName = "Correction owner ${System.nanoTime()}"
            val userSet = database.createSet(setName, "")
            database.linkExistingCard(userSet, original.id)
            database.recordAnswer(original.id, true)
            val scheduler = CardScheduler()
            val now = System.currentTimeMillis()
            val previousSchedule = database.getScheduledCardsByIds(listOf(original.id)).single()
            val answered = scheduler.answer(scheduler.beginCycle(previousSchedule), true, now)
            database.saveScheduledCards(listOf(scheduler.scheduleManualReview(answered, 8L * 24 * 60 * 60 * 1000, now)))
            val schedule = database.getScheduledCardsByIds(listOf(original.id))
            val corrected = original.copy(
                hanzi = original.hanzi + "修", pinyin = original.pinyin + " xiū",
                translation = "Исправленный перевод", note = "Локальное примечание", partOfSpeech = "глагол",
            )
            database.updateSystemCard(hsk.id, corrected, "Corrected translation")
            assertEquals(corrected.hanzi, database.getCards(userSet).single().hanzi)
            assertEquals(schedule, database.getScheduledCardsByIds(listOf(original.id)))
            assertEquals(1, database.getCards(hsk.id).first { it.id == original.id }.correctAnswers)
            database.close()
            database = HanziDatabase(context)
            assertEquals(corrected.pinyin, database.getCards(hsk.id).first { it.id == original.id }.pinyin)

            // Exercise the real catalogue update path, including its identity matching.
            database.writableDatabase.execSQL("UPDATE application_settings SET value = '0' WHERE key = 'system_catalog_version'")
            database.close()
            database = HanziDatabase(context)
            val afterRefresh = database.getCards(hsk.id).first { it.id == original.id }
            assertEquals(corrected.hanzi, afterRefresh.hanzi)
            assertEquals(corrected.translation, afterRefresh.translation)
            assertEquals(corrected.note, afterRefresh.note)
            assertEquals(corrected.partOfSpeech, afterRefresh.partOfSpeech)
            assertTrue(afterRefresh.isSystem)
            assertEquals(originalCount, database.getCards(hsk.id).size)
            assertEquals(schedule, database.getScheduledCardsByIds(listOf(original.id)))
            assertEquals("Corrected translation", database.getCardTranslation(original.id, "en"))

            val snapshot = JSONObject(database.exportProgressSnapshot())
            val keys = snapshot.getJSONObject("system_card_keys")
            val key = keys.getJSONObject(original.id.toString())
            assertEquals(original.hanzi, key.getString("hanzi"))
            assertEquals(original.pinyin, key.getString("pinyin"))
            // A different device need not use the same numeric system-card ID.
            val foreignId = 9_000_000L
            keys.remove(original.id.toString())
            keys.put(foreignId.toString(), key)
            val tables = snapshot.getJSONObject("tables")
            tables.keys().forEach { name ->
                val rows = tables.getJSONArray(name)
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    if (row.optLong("card_id", -1) == original.id) row.put("card_id", foreignId)
                }
            }
            database.updateSystemCard(hsk.id, corrected.copy(translation = "Более поздняя локальная правка"), "Later correction")
            database.importProgressSnapshot(snapshot.toString())
            val restored = database.getCards(hsk.id).first { it.id == original.id }
            assertEquals(corrected.translation, restored.translation)
            assertEquals(corrected.hanzi, restored.hanzi)
            assertEquals("Corrected translation", database.getCardTranslation(original.id, "en"))
            assertEquals(schedule, database.getScheduledCardsByIds(listOf(original.id)))
            val restoredUserSet = database.getSets().first { it.name == setName }.id
            assertEquals(original.id, database.getCards(restoredUserSet).single().id)

            // A pre-feature snapshot restores the catalogue, not stale local corrections.
            val oldBackup = JSONObject(baseline).put("version", 11)
            oldBackup.getJSONObject("tables").remove("system_card_corrections")
            database.importProgressSnapshot(oldBackup.toString())
            assertEquals(original, database.getCards(hsk.id).first { it.id == original.id })
        } finally {
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }

    @Test fun ordinaryUpdateCannotEditSharedCardAndMigrationKeepsPhraseHistory() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val hsk = database.getSets().first { it.name == "HSK-1" }
        val original = database.getCards(hsk.id).first()
        val setId = database.createSet("Protected correction ${System.nanoTime()}", "")
        try {
            database.linkExistingCard(setId, original.id)
            database.updateCard(original.copy(translation = "Недопустимая правка"))
            database.updateCard(original.copy(isSystem = false, translation = "Обход защиты"))
            assertEquals(original, database.getCards(setId).single())
            val other = database.getCards(hsk.id).first { it.id != original.id }
            assertThrows(IllegalArgumentException::class.java) {
                database.updateSystemCard(hsk.id, original.copy(hanzi = other.hanzi, pinyin = other.pinyin), "")
            }
            assertEquals(original, database.getCards(setId).single())
            assertThrows(IllegalArgumentException::class.java) {
                database.updateSystemCard(setId, other.copy(translation = "Карточки нет в выбранном словаре"), "")
            }
            assertEquals(original, database.getCards(setId).single())
            val phrases = database.getPhrases(hsk.id)
            val streaks = database.getPhraseLearningStreaks()
            database.onUpgrade(database.writableDatabase, 40, 41)
            assertEquals(phrases, database.getPhrases(hsk.id))
            assertEquals(streaks, database.getPhraseLearningStreaks())
        } finally {
            database.deleteSet(setId)
            database.close()
        }
    }
}
