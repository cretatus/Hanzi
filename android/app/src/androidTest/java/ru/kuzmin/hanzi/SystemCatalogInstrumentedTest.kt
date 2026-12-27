package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.data.HanziDatabase
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class SystemCatalogInstrumentedTest {
    private fun isolatedContext(): ContextWrapper {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "catalog-${UUID.randomUUID()}").apply { mkdirs() }
        return object : ContextWrapper(context) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }
    }

    private fun legacyContext() = isolatedContext().also { context ->
        // AAPT transparently expands source .gz assets and removes that suffix.
        InstrumentationRegistry.getInstrumentation().context.assets.open("catalog-v32.db").use { input ->
            context.getDatabasePath("hanzi.db").outputStream().use { input.copyTo(it) }
        }
    }

    private fun digest(db: SQLiteDatabase, sql: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) for (i in 0 until cursor.columnCount) {
                val value = if (cursor.isNull(i)) "N" else "V${cursor.getString(i).length}:${cursor.getString(i)}"
                hash.update(value.toByteArray(Charsets.UTF_8))
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    private val catalogQueries = listOf(
        "SELECT s.name,c.hanzi,c.pinyin,c.translation,c.note,c.part_of_speech FROM cards c JOIN card_set_entries e ON e.card_id=c.id JOIN card_sets s ON s.id=e.set_id WHERE s.is_read_only=1 ORDER BY s.name,c.id",
        "SELECT s.name,c.hanzi,c.pinyin,t.language_code,t.translation FROM card_translations t JOIN cards c ON c.id=t.card_id JOIN card_set_entries e ON e.card_id=c.id JOIN card_sets s ON s.id=e.set_id WHERE s.is_read_only=1 ORDER BY s.name,c.id,t.language_code",
        "SELECT s.name,p.text_key,p.phrase_number,p.content,p.pinyin,p.translation,p.construction,p.exercise_types,p.exercise_data,p.card_exercise_data FROM dictionary_phrases p JOIN card_sets s ON s.id=p.set_id ORDER BY s.name,p.text_key,p.phrase_number",
        "SELECT s.name,p.text_key,p.phrase_number,t.language_code,t.translation FROM phrase_translations t JOIN dictionary_phrases p ON p.id=t.phrase_id JOIN card_sets s ON s.id=p.set_id ORDER BY s.name,p.text_key,p.phrase_number,t.language_code",
        "SELECT s.name,p.text_key,p.phrase_number,c.hanzi,c.pinyin,pc.position FROM dictionary_phrase_cards pc JOIN cards c ON c.id=pc.card_id JOIN dictionary_phrases p ON p.id=pc.phrase_id JOIN card_sets s ON s.id=p.set_id ORDER BY s.name,p.text_key,p.phrase_number,pc.position",
    )

    @Test fun cleanInstallAndUpgradeAgreeAfterIdentityConsolidation() {
        val expectedPhraseCount = org.json.JSONObject(InstrumentationRegistry.getInstrumentation().targetContext.assets
            .open("system_catalog.json").bufferedReader().use { it.readText() }).getJSONArray("phrases").length()
        val legacy = legacyContext()
        val raw = SQLiteDatabase.openDatabase(legacy.getDatabasePath("hanzi.db").path, null, SQLiteDatabase.OPEN_READONLY)
        // v32 reseeded phrases twice with foreign keys disabled, leaving unreachable
        // old links/translations. This refactor must not introduce any new orphans.
        val oldOrphans = try { raw.rawQuery("PRAGMA foreign_key_check", null).use { it.count } } finally { raw.close() }
        // Tone-only aliases intentionally consolidate now; compare the two installation paths.
        val expected = HanziDatabase(legacy).let { db -> try { catalogQueries.map { digest(db.readableDatabase, it) } } finally { db.close() } }
        for (context in listOf(isolatedContext(), legacy)) {
            val db = HanziDatabase(context)
            try {
                assertEquals(listOf(300, 197, 499, 998, 1597, 1795, 8000),
                    db.getSets().filter { it.isReadOnly }.sortedBy { it.id }.map { it.cardCount })
                catalogQueries.forEachIndexed { index, sql -> assertEquals("Catalogue query $index", expected[index], digest(db.readableDatabase, sql)) }
                assertEquals(expectedPhraseCount, db.getAllPhrases().size)
                val words = db.getSets().filter { it.isReadOnly }.flatMap { db.getCards(it.id) }
                assertEquals("или; всё ещё; лучше",words.first { it.hanzi=="还是" }.translation)
                assertEquals("болеть; больно; болезненный",words.first { it.hanzi=="疼" }.translation)
                assertEquals("луг, газон, лужайка",words.first { it.hanzi=="草地" }.translation)
                assertEquals("воспроизводить, транслировать; проигрывать (запись, видео)",words.first { it.hanzi=="播放" }.translation)
                assertEquals("búxǔ",words.first { it.hanzi=="不许" }.pinyin)
                assertEquals("спрашивать дорогу; расспрашивать о пути",words.first { it.hanzi=="问路" }.translation)
                assertEquals("не надо; нельзя; не (запрет)", words.first { it.hanzi == "不要" }.translation)
                assertEquals("fèiyòng", words.first { it.hanzi == "费用" }.pinyin)
                assertEquals("натуральная кожа", words.first { it.hanzi == "真皮" }.translation)
                val duan = words.first { it.hanzi == "段" }
                assertEquals("отрезок; абзац; кусок", duan.translation)
                assertEquals("part", db.getCardTranslation(duan.id, "en"))
                assertEquals("войти (туда)",words.first { it.hanzi=="进去" }.translation)
                assertEquals("дело; событие; обстоятельство",words.first { it.hanzi=="事情" }.translation)
                assertEquals("ехать (на транспорте); совершать поездку",words.first { it.hanzi=="乘坐" }.translation)
                assertEquals("kāiwánxiào",words.first { it.hanzi=="开玩笑" }.pinyin)
                assertEquals("тратить впустую; расточать; транжирить",words.first { it.hanzi=="浪费" }.translation)
                assertEquals("qiántái",words.first { it.hanzi=="前台" }.pinyin)
                assertEquals("juànzōng",words.first { it.hanzi=="卷宗" }.pinyin)
                assertEquals("ложиться спать, отходить ко сну (книжн.)",words.first { it.hanzi=="就寝" }.translation)
                if (context === legacy) assertTrue("No new orphan rows", db.readableDatabase.rawQuery("PRAGMA foreign_key_check", null).use { it.count <= oldOrphans })
                else assertTrue(db.readableDatabase.rawQuery("PRAGMA foreign_key_check", null).use { !it.moveToFirst() })
            } finally { db.close() }
        }
    }

    @Test fun upgradeKeepsIdsProgressUserDictionariesAndManualCorrections() {
        val context = legacyContext()
        var db = HanziDatabase(context)
        try {
            val hsk = db.getSets().single { it.name == "HSK-4" }
            val card = db.getCards(hsk.id).single { it.hanzi == "收费" }
            val user = db.createSet("Личный словарь", "Не менять")
            db.linkExistingCard(user, card.id)
            db.addCard(user, "自定义", "zìdìngyì", "Своё слово", "Заметка")
            db.recordAnswer(card.id, true, exerciseType = "HANZI_TO_TRANSLATION")
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(card.id)).map { it.copy(
                status = ru.kuzmin.hanzi.training.CardStatus.LEARNING, cycleCorrect = 3, globalCorrectStreak = 10) })
            db.updateSystemCard(user, card.copy(translation = "Моя ручная правка", note = "Не заменять"), "My correction")
            val phrase = db.getPhrases(hsk.id).first()
            db.recordPhraseAnswer(phrase.id, true)
            db.recordSentenceOrderAnswer(phrase.id, true, true)
            // Both the last release and earlier metadata-only releases must use the same safe updater.
            for (version in listOf(40, 39, 38, 37, 36, 35, 34, 33, 32, 29)) {
                if(version==37) {
                    val haishi=db.getCards(db.getSets().single { it.name=="HSK-2" }.id).single { it.hanzi=="还是" }
                    db.writableDatabase.execSQL("UPDATE cards SET translation=? WHERE id=?",arrayOf("или",haishi.id))
                    db.saveCardTranslation(haishi.id,"ru","или")
                }
                if(version==36) {
                    val grass=db.getCards(db.getSets().single { it.name=="HSK-3" }.id).single { it.hanzi=="草地" }
                    db.writableDatabase.execSQL("UPDATE cards SET translation=? WHERE id=?",arrayOf("трава",grass.id))
                    db.saveCardTranslation(grass.id,"ru","трава")
                    val prohibit=db.getCards(db.getSets().single { it.name=="HSK-6" }.id).single { it.hanzi=="不许" }
                    db.writableDatabase.execSQL("UPDATE cards SET pinyin=? WHERE id=?",arrayOf("bùxǔ",prohibit.id))
                }
                if(version==35) {
                    val shiqing=db.getCards(db.getSets().single { it.name=="HSK-2" }.id).single { it.hanzi=="事情" }
                    db.writableDatabase.execSQL("UPDATE cards SET translation=? WHERE id=?",
                        arrayOf("дело, дела; вопрос; событие, обстоятельство",shiqing.id))
                    db.saveCardTranslation(shiqing.id,"ru","дело, дела; вопрос; событие, обстоятельство")
                }
                if(version==34) {
                    // Reproduce a genuine metadata change from the previous release.
                    val juan=db.getCards(db.getSets().single { it.name=="Общий китайский" }.id).single { it.hanzi=="卷宗" }
                    db.writableDatabase.execSQL("UPDATE cards SET pinyin=?,translation=? WHERE id=?",
                        arrayOf("juǎn zōng","дело; канцелярское",juan.id))
                    db.saveCardTranslation(juan.id,"ru","дело; канцелярское")
                }
                val tables = listOf("card_sets", "card_set_entries", "card_scheduler", "training_answers",
                    "dictionary_phrase_cards", "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress")
                fun stateSql(table: String) = "SELECT * FROM $table ORDER BY " + when (table) {
                    "dictionary_phrase_cards" -> "phrase_id,card_id"
                    "card_set_entries" -> "set_id,card_id"
                    else -> "rowid"
                }
                val before = tables.associateWith { digest(db.readableDatabase, stateSql(it)) }
                val ids = digest(db.readableDatabase, "SELECT id,hanzi FROM cards ORDER BY id")
                val phraseIds = digest(db.readableDatabase, "SELECT id,set_id,text_key,phrase_number FROM dictionary_phrases ORDER BY id")
                db.writableDatabase.execSQL("UPDATE application_settings SET value=? WHERE key='system_catalog_version'", arrayOf(version.toString()))
                db.close()
                db = HanziDatabase(context)
                assertEquals("Моя ручная правка", db.getCards(user).single { it.id == card.id }.translation)
                assertEquals("My correction", db.getCardTranslation(card.id, "en"))
                assertEquals(ids, digest(db.readableDatabase, "SELECT id,hanzi FROM cards ORDER BY id"))
                val grass=db.getCards(db.getSets().single { it.name=="HSK-3" }.id).single { it.hanzi=="草地" }
                assertEquals("луг, газон, лужайка",grass.translation)
                assertEquals("луг, газон, лужайка",db.getCardTranslation(grass.id,"ru"))
                assertEquals("búxǔ",db.getCards(db.getSets().single { it.name=="HSK-6" }.id).single { it.hanzi=="不许" }.pinyin)
                val juan=db.getCards(db.getSets().single { it.name=="Общий китайский" }.id).single { it.hanzi=="卷宗" }
                assertEquals("juànzōng",juan.pinyin)
                assertEquals("дело, папка с документами; архивный файл",juan.translation)
                val shiqing=db.getCards(db.getSets().single { it.name=="HSK-2" }.id).single { it.hanzi=="事情" }
                assertEquals("дело; событие; обстоятельство",shiqing.translation)
                val haishi=db.getCards(db.getSets().single { it.name=="HSK-2" }.id).single { it.hanzi=="还是" }
                assertEquals("или; всё ещё; лучше",haishi.translation)
                assertEquals(phraseIds, digest(db.readableDatabase, "SELECT id,set_id,text_key,phrase_number FROM dictionary_phrases ORDER BY id"))
                tables.forEach { assertEquals(it, before[it], digest(db.readableDatabase, stateSql(it))) }
            }
        } finally { db.close() }
    }
}
