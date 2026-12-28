package ru.kuzmin.hanzi

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardStatus

class SentenceOrderProgressInstrumentedTest {
    @Test fun fullCorrectionRestoresMasteryWithoutAdvancingDifficultyOrStreak() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Correction phrase regression", "")
            val words = listOf("甲乙", "丙丁", "戊己").map { db.addCard(set, it, "test", "test", "") }
            db.saveScheduledCards(db.getScheduledCardsByIds(words).map { it.copy(status = CardStatus.MASTERED) })
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "corrected", number = 1,
                content = "甲乙丙丁戊己。", pinyin = "", translation = "", construction = ""), words)
            db.recordSentenceOrderAnswer(phrase, true, true, 3, 0)
            db.recordSentenceOrderAnswer(phrase, false, true, 3, 1)
            val level = db.getSentenceOrderLevels().getValue(phrase)
            assertFalse(phrase in db.getFullAssemblyPhraseIds())
            db.confirmCorrectedFullAssembly(phrase)
            assertTrue(phrase in db.getFullAssemblyPhraseIds())
            assertEquals(level, db.getSentenceOrderLevels()[phrase])
            assertEquals(0, db.getSentenceOrderStreaks()[phrase])
            sql.rawQuery("SELECT last_assembly_result,full_assembly_last_success_at FROM phrase_order_progress WHERE phrase_id=?",
                arrayOf(phrase.toString())).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); assertTrue(c.getLong(1) > 0)
            }
            db.recordSentenceOrderAnswer(phrase, false, true, 3, level)
            assertFalse(phrase in db.getFullAssemblyPhraseIds())
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun unusedBorrowCompoundDoesNotBlockNewPhrasesAndKeepsItsProgressUntouched() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            db.saveTrainingSettings(TrainingSettings(0, 20))
            val set = db.createSet("Borrow phrase regression", "")
            val texts = listOf("不行", "我", "一定", "要", "借", "到", "十万")
            val ids = texts.map { db.addCard(set, it, "test", "test", "") }
            val compound = db.addCard(set, "借到", "jiè dào", "занять", "")
            val alias = db.addCard(set, "一定", "yīdìng", "обязательно", "")
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).map { it.copy(status = CardStatus.MASTERED) })
            val phraseId = db.savePhrase(DictionaryPhrase(setId = set, textKey = "borrow", number = 1,
                content = "“不行，我一定要借到十万。”", pinyin = "", translation = "Нет, я обязательно должен занять сто тысяч", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "不行我一定要借到十万",
                    orderingTokens = listOf("不行", "我", "一定", "要", "借到", "十万")))), ids + compound + alias)
            db.recordSentenceOrderAnswer(phraseId, true, true, 7)
            val untouched = db.getCardLearningDetails(compound)
            val phrase = db.getPhrases(set).single()
            assertEquals(ids, db.getPhraseWordCardIds(listOf(phrase)).getValue(phraseId))
            assertEquals(setOf(phraseId), db.getLearnedPhraseIds(listOf(phraseId)))
            assertTrue(db.getPhraseTrainingPhrases(set, userTextsOnly = true, includeWithoutFullAssembly = true).isEmpty())
            val borrow = ids[texts.indexOf("借")]
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(borrow)).map { it.copy(status = CardStatus.LEARNING) })
            assertTrue(db.getLearnedPhraseIds(listOf(phraseId)).isEmpty())
            assertEquals(listOf(phraseId), db.getPhraseTrainingPhrases(set, userTextsOnly = true, includeWithoutFullAssembly = true).map { it.id })
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(borrow)).map { it.copy(status = CardStatus.MASTERED) })
            assertEquals(setOf(phraseId), db.getLearnedPhraseIds(listOf(phraseId)))
            assertEquals(untouched, db.getCardLearningDetails(compound))
            assertEquals(CardStatus.NEW, db.getScheduledCardsByIds(listOf(compound, alias)).first().status)
            assertTrue(db.getScheduledCardsByIds(listOf(compound, alias)).all { it.status == CardStatus.NEW && it.totalPresentations == 0 })
            // A real exercise word with no technical link still gets its actual answer credit.
            val sparse = db.savePhrase(phrase.copy(id = 0, textKey = "sparse"), listOf(ids.first()))
            assertEquals(ids, db.getPhraseWordCardIds(listOf(db.getPhrases(set).first { it.id == sparse })).getValue(sparse))
            assertEquals(listOf(borrow), db.getSentenceOrderCreditedCardIds(sparse, setOf("借")))
            assertEquals(emptyList<Long>(), db.getSentenceOrderCreditedCardIds(sparse, setOf("未知")))
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun difficultyMigrationKeepsStreaksAndMasteryWithoutReseeding() {
        val helper = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        SQLiteDatabase.create(null).use { memory ->
            memory.execSQL("CREATE TABLE phrase_order_progress(phrase_id INTEGER PRIMARY KEY, correct_streak INTEGER NOT NULL DEFAULT 0, full_assembly_correct INTEGER NOT NULL DEFAULT 0)")
            memory.execSQL("INSERT INTO phrase_order_progress VALUES(1, 9, 1), (2, 2, 0)")
            helper.onUpgrade(memory, 45, 46)
            helper.onUpgrade(memory, 45, 46)
            memory.rawQuery("SELECT correct_streak, full_assembly_correct, difficulty_level FROM phrase_order_progress ORDER BY phrase_id", null).use {
                assertTrue(it.moveToFirst()); assertEquals(9, it.getInt(0)); assertEquals(1, it.getInt(1)); assertEquals(9, it.getInt(2))
                assertTrue(it.moveToNext()); assertEquals(2, it.getInt(0)); assertEquals(0, it.getInt(1)); assertEquals(2, it.getInt(2))
            }
        }
        helper.close()
    }

    @Test fun partialAndFullProgressSurviveBackupAndOldBackupsRemainCompatible() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        try {
            val setName = "Progressive assembly ${System.nanoTime()}"
            var setId = database.createSet(setName, "")
            val words = listOf("我", "想", "喝", "茶").map { text -> database.getTextImportCards().first { it.hanzi == text && it.isSystem } }
            words.forEach { database.linkExistingCard(setId, it.id) }
            var phraseId = database.savePhrase(DictionaryPhrase(setId = setId, textKey = "progressive", number = 1,
                content = "我想喝茶。", pinyin = "", translation = "", construction = ""), words.map { it.id })
            fun pending() = database.getPhraseTrainingPhrases(setId, userTextsOnly = true,
                maxCorrectStreakExclusive = 3, includeWithoutFullAssembly = true).any { it.id == phraseId }
            fun refreshIds() {
                setId = database.getSets().single { it.name == setName }.id
                phraseId = database.getPhrases(setId).single().id
            }
            repeat(3) {
                database.recordPhraseAnswer(phraseId, true)
                database.recordSentenceOrderAnswer(phraseId, true, fullAssembly = false)
            }
            database.saveScheduledCards(database.getScheduledCardsByIds(words.map { it.id }).map {
                it.copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = System.currentTimeMillis() + 86_400_000)
            })
            assertTrue(pending()) // The shared streak alone must not hide an unfinished phrase.
            assertFalse(phraseId in database.getFullAssemblyPhraseIds())
            assertTrue(database.getLearnedPhraseIds(listOf(phraseId)).isEmpty())
            val partial = database.exportProgressSnapshot()
            assertEquals(28, JSONObject(partial).getInt("version"))
            database.recordSentenceOrderAnswer(phraseId, true, fullAssembly = true)
            // A full assembly needs no shared streak, but all its words must be learned.
            database.recordPhraseAnswer(phraseId, false)
            database.saveScheduledCards(database.getScheduledCardsByIds(words.map { it.id }).map {
                it.copy(status = CardStatus.LEARNING, nextReviewAt = 0, cycleCorrect = 0)
            })
            assertTrue(pending())
            assertTrue(database.getLearnedPhraseIds(listOf(phraseId)).isEmpty())
            database.saveScheduledCards(database.getScheduledCardsByIds(words.map { it.id }).map {
                it.copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = System.currentTimeMillis() + 86400000)
            })
            assertFalse(pending())
            assertEquals(setOf(phraseId), database.getLearnedPhraseIds(listOf(phraseId)))
            repeat(8) { database.recordSentenceOrderAnswer(phraseId, true, true, 9) }
            val level = database.getSentenceOrderLevels().getValue(phraseId)
            database.recordSentenceOrderAnswer(phraseId, false, true, 9)
            assertEquals((level - 2).coerceAtLeast(0), database.getSentenceOrderLevels()[phraseId])
            assertEquals(0, database.getSentenceOrderStreaks()[phraseId])
            assertTrue(pending())
            database.recordSentenceOrderAnswer(phraseId, true, true, 9)
            database.saveTrainingSession(TrainingSession(ExerciseType.SENTENCE_ORDER, listOf(words.first().id), 0, sentenceRetryPhraseId = phraseId))
            val complete = database.exportProgressSnapshot()
            database.importProgressSnapshot(partial)
            refreshIds()
            assertTrue(pending())
            assertFalse(phraseId in database.getFullAssemblyPhraseIds())
            database.importProgressSnapshot(complete)
            refreshIds()
            assertFalse(pending())
            assertTrue(phraseId in database.getFullAssemblyPhraseIds())
            assertEquals(phraseId, database.getTrainingSession()!!.sentenceRetryPhraseId)
            assertEquals((level - 2).coerceAtLeast(0) + 1, database.getSentenceOrderLevels()[phraseId])
            database.recordPhraseAnswer(phraseId, false)
            database.recordSentenceOrderAnswer(phraseId, false, fullAssembly = true)
            assertTrue(pending())
            assertFalse(phraseId in database.getFullAssemblyPhraseIds())

            val legacy = JSONObject(complete).put("version", 13)
            val rows = legacy.getJSONObject("tables").getJSONArray("phrase_order_progress")
            repeat(rows.length()) {
                rows.getJSONObject(it).remove("full_assembly_correct")
                rows.getJSONObject(it).remove("difficulty_level")
            }
            database.importProgressSnapshot(legacy.toString())
            refreshIds()
            assertFalse(pending()) // Old successful exercises were always full assemblies.
            assertTrue(phraseId in database.getFullAssemblyPhraseIds())

            assertEquals(words.filter { it.hanzi in setOf("我", "茶") }.map { it.id }.toSet(),
                database.getSentenceOrderCreditedCardIds(phraseId, setOf("我", "茶")).toSet())
            assertEquals(emptyList<Long>(), database.getSentenceOrderCreditedCardIds(phraseId, setOf("他")))
            assertEquals(4, database.getSentenceOrderCreditedCardIds(phraseId, words.map { it.hanzi }.toSet()).size)
        } finally {
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }

    @Test fun migrationPreservesOldFullAssembliesAndDoesNotBackfillPartialAnswersAgain() {
        val helper = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        SQLiteDatabase.create(null).use { memory ->
            memory.execSQL("CREATE TABLE phrase_order_progress(phrase_id INTEGER PRIMARY KEY, correct_streak INTEGER NOT NULL DEFAULT 0)")
            memory.execSQL("CREATE TABLE training_settings(word_correct_answers_required INTEGER, review_starting_correct_answers INTEGER)")
            memory.execSQL("INSERT INTO phrase_order_progress VALUES(1, 2), (2, 0)")
            helper.onUpgrade(memory, 42, 43)
            val flags = memory.rawQuery("SELECT full_assembly_correct FROM phrase_order_progress ORDER BY phrase_id", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getInt(0)) }
            }
            assertEquals(listOf(1, 0), flags)
            memory.execSQL("INSERT INTO phrase_order_progress VALUES(3, 2, 0)")
            helper.onUpgrade(memory, 42, 43)
            assertEquals(0, memory.rawQuery("SELECT full_assembly_correct FROM phrase_order_progress WHERE phrase_id=3", null)
                .use { it.moveToFirst(); it.getInt(0) })
        }
        helper.close()
    }
}
