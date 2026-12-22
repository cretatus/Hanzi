package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class CardIdentityInstrumentedTest {
    private fun fixture(test: (HanziDatabase) -> Unit) {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try { test(db) } finally { sql.endTransaction(); db.close() }
    }

    @Test fun listImportCorrectsUserTonesProtectsSystemAndKeepsDifferentLettersSeparate() = fixture { db ->
        val set = db.createSet("Identity import", "")
        val user = db.addCard(set, "测试调", "cē shí", "Прежний перевод", "Примечание")
        db.recordAnswer(user, true)
        val schedule = db.getScheduledCardsByIds(listOf(user))
        db.importCardListRows(set, listOf(CardListRow("测试调", " cè\tshì ", "Другой перевод")))
        val updated = db.getCards(set).single()
        assertEquals(user, updated.id)
        assertEquals("cèshì", updated.pinyin)
        assertEquals("Прежний перевод", updated.translation)
        assertEquals("Примечание", updated.note)
        assertEquals(1, updated.correctAnswers)
        assertEquals(schedule, db.getScheduledCardsByIds(listOf(user)))
        db.importCardListRows(set, listOf(CardListRow("测试读", "zhòng", "Первое чтение"), CardListRow("测试读", "chóng", "Другое чтение"),
            CardListRow("测试绿", "lù", "lu"), CardListRow("测试绿", "lǜ", "lü"),
            CardListRow("测试批", "dēng děng", "Первый перевод"), CardListRow("测试批", "děngděng", "Второй перевод")))
        assertEquals(2, db.getCards(set).count { it.hanzi == "测试读" })
        assertEquals(2, db.getCards(set).count { it.hanzi == "测试绿" })
        assertEquals("děngděng", db.getCards(set).single { it.hanzi == "测试批" }.pinyin)
        val system = db.getCardsByIds(db.getTextImportCards().filter { cardHanziKey(it.hanzi) == "等" && it.isSystem }.map { it.id }).single()
        val differentTone = if (system.pinyin == "dēng") "dèng" else "dēng"
        val english = db.getCardTranslation(system.id, "en")
        val systemState = db.getScheduledCardsByIds(listOf(system.id))
        db.importCardsLinkingExisting(set, listOf(Triple("等", differentTone, "Импортированный перевод")))
        assertEquals(system, db.getCards(set).single { it.id == system.id })
        db.importCardsLinkingExisting(set, listOf(Triple("等", differentTone, "Импортированный перевод")), true)
        assertEquals(system.copy(pinyin = differentTone, translation = "Импортированный перевод"), db.getCards(set).single { it.id == system.id })
        assertEquals(systemState, db.getScheduledCardsByIds(listOf(system.id)))
        assertEquals(english, db.getCardTranslation(system.id, "en"))
        db.readableDatabase.rawQuery("SELECT corrected_data FROM system_card_corrections WHERE card_id=?", arrayOf(system.id.toString())).use {
            assertTrue(it.moveToFirst()); assertEquals(differentTone, JSONObject(it.getString(0)).getString("pinyin"))
        }
    }

    @Test fun upgradeMergesLinksHistoryAndBetterProgressAndRemapsSavedExercise() = fixture { db ->
        val sql = db.writableDatabase
        val set = db.createSet("Identity merge", "")
        val otherSet = db.createSet("Identity other", "")
        val system = db.getTextImportCards().single { cardHanziKey(it.hanzi) == "等" && it.isSystem }
        db.linkExistingCard(set, system.id)
        val duplicate = db.addCard(otherSet, "等", "dēng", "ждать", "")
        db.recordAnswer(system.id, true)
        db.recordAnswer(duplicate, true)
        db.recordAnswer(duplicate, false)
        val originalCorrect = db.getCardsByIds(listOf(system.id, duplicate)).sumOf { it.correctAnswers }
        val beforeHistory = sql.rawQuery("SELECT COUNT(*) FROM training_answers WHERE card_id IN (?,?)", arrayOf(system.id.toString(), duplicate.toString())).use { it.moveToFirst(); it.getInt(0) }
        val advanced = ScheduledCard(duplicate, status = CardStatus.MASTERED, globalCorrectStreak = 10, successfulReviewCycles = 3,
            totalPresentations = 12, totalCorrect = 11, totalErrors = 1)
        db.saveScheduledCards(listOf(ScheduledCard(system.id, status = CardStatus.LEARNING, cycleCorrect = 2), advanced))
        val savedAdvanced=db.getScheduledCardsByIds(listOf(duplicate)).single()
        assertEquals(CardStatus.REVIEW_WAITING,savedAdvanced.status)
        assertEquals(ANNUAL_REVIEW_INTERVAL_MILLIS,savedAdvanced.reviewIntervalMillis)
        val phrase = db.savePhrase(DictionaryPhrase(setId = otherSet, textKey = "identity-fixture", number = 1,
            content = "等等。", pinyin = "dēng děng", translation = "Жди.", construction = "",
            cardExerciseData = mapOf("等\u0000dēng" to mapOf(ExerciseType.SENTENCE_GAP to PhraseExerciseData("____", "等", listOf("等", "喝"))))), listOf(duplicate))
        sql.execSQL("INSERT OR REPLACE INTO writing_progress(hanzi,required_tail_strokes) VALUES(?,?)", arrayOf("等", 2))
        sql.execSQL("INSERT OR REPLACE INTO phrase_card_training_progress(card_id,phrase_id,correct_streak,exercise_count) VALUES(?,?,?,?)", arrayOf(duplicate, phrase, 3, 4))
        sql.execSQL("INSERT OR REPLACE INTO phrase_card_training_progress(card_id,phrase_id,correct_streak,exercise_count) VALUES(?,?,?,?)", arrayOf(system.id, phrase, 1, 2))
        sql.execSQL("INSERT INTO successful_review_events(card_id,set_id,happened_at) VALUES(?,?,?)", arrayOf(duplicate, otherSet, 12345))
        db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, listOf(duplicate, system.id), 2,
            WordMatchingBoard(listOf(duplicate, system.id), listOf(system.id, duplicate), setOf(duplicate)),
            PhraseMatchingQueue(listOf(duplicate, system.id), listOf(duplicate), listOf(system.id)), phrase,listOf(duplicate,system.id)))
        // Exercise the real upgrade hook and its marker, not just the merge helper.
        sql.delete("application_settings", "key='card_identity_version'", null)
        db.onOpen(sql)
        assertEquals(setOf(system.id), db.getSetCardIds(otherSet))
        assertEquals(setOf(system.id), db.getSetCardIds(set))
        assertEquals(setOf(system.id), db.getPhrases(otherSet).single().linkedCardIds.toSet())
        assertTrue("等\u0000${system.pinyin.replace(" ", "")}" in db.getPhrases(otherSet).single().cardExerciseData)
        assertEquals(savedAdvanced.copy(cardId = system.id), db.getScheduledCardsByIds(listOf(system.id)).single())
        assertEquals(originalCorrect, db.getCardsByIds(listOf(system.id)).single().correctAnswers)
        assertTrue(db.getCardsByIds(listOf(duplicate)).isEmpty())
        sql.rawQuery("SELECT COUNT(*) FROM training_answers WHERE card_id=?", arrayOf(system.id.toString())).use { it.moveToFirst(); assertEquals(beforeHistory, it.getInt(0)) }
        sql.rawQuery("SELECT required_tail_strokes FROM writing_progress WHERE hanzi='等'", null).use { assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)) }
        sql.rawQuery("SELECT correct_streak,exercise_count FROM phrase_card_training_progress WHERE card_id=? AND phrase_id=?", arrayOf(system.id.toString(), phrase.toString())).use { assertTrue(it.moveToFirst()); assertEquals(3, it.getInt(0)); assertEquals(6, it.getInt(1)) }
        sql.rawQuery("SELECT card_id FROM successful_review_events WHERE set_id=? AND happened_at=12345", arrayOf(otherSet.toString())).use { assertTrue(it.moveToFirst()); assertEquals(system.id, it.getLong(0)) }
        val session = db.getTrainingSession()!!
        assertEquals(listOf(system.id),session.activeCardIds)
        assertEquals(listOf(system.id), session.roundCardIds)
        assertTrue(session.matchingBoard!!.valid())
        assertEquals(setOf(system.id), session.matchingBoard.matched)
        assertTrue(session.phraseMatchingQueue!!.valid())
        assertTrue(session.phraseMatchingQueue.remainingIds.isEmpty())
        assertEquals(phrase, session.sentenceRetryPhraseId)
        db.onOpen(sql)
        assertEquals(savedAdvanced.copy(cardId = system.id), db.getScheduledCardsByIds(listOf(system.id)).single())
    }

    @Test fun oldBackupWithSeparateSystemIdentitiesMergesAfterRestoringAllProgress() = fixture { db ->
        val sql = db.writableDatabase
        val set = db.createSet("Old identity backup", "")
        val system = db.getTextImportCards().single { cardHanziKey(it.hanzi) == "等" && it.isSystem }
        db.linkExistingCard(set, system.id)
        val duplicate = db.addCard(set, "等", "dēng", "вторая запись", "")
        sql.execSQL("UPDATE cards SET is_system=1 WHERE id=?", arrayOf(duplicate))
        db.recordAnswer(system.id, true)
        db.recordAnswer(duplicate, true)
        val correct = db.getCards(set).sumOf { it.correctAnswers }
        db.saveScheduledCards(listOf(ScheduledCard(system.id, status = CardStatus.LEARNING, cycleCorrect = 2, totalPresentations = 2, totalCorrect = 2),
            ScheduledCard(duplicate, status = CardStatus.MASTERED, globalCorrectStreak = 10, totalPresentations = 10, totalCorrect = 10)))
        val snapshot = db.exportProgressSnapshot()
        mergeDuplicateCardIdentities(sql)
        repeat(2) {
            db.importProgressSnapshot(snapshot)
            val restoredSet = db.getSets().single { it.name == "Old identity backup" }
            val card = db.getCards(restoredSet.id).single()
            assertEquals(correct, card.correctAnswers)
            val state = db.getScheduledCardsByIds(listOf(card.id)).single()
            assertEquals(CardStatus.REVIEW_WAITING, state.status)
            assertEquals(ANNUAL_REVIEW_INTERVAL_MILLIS,state.reviewIntervalMillis)
            assertEquals(10, state.globalCorrectStreak)
            assertEquals(12, state.totalCorrect)
            assertEquals(12, state.totalPresentations)
        }
    }

    @Test fun phraseImportReusesToneVariantsAndCorrectsOnlyUserWords() = fixture { db ->
        val set = db.createSet("Phrase reading identity", "")
        val user = db.addCard(set, "星雾茶", "xīng wù chá", "звёздный чай", "")
        val json = """{"version":1,"phrases":[{"content":"我喝星雾茶。","translation":"Я пью чай.","words":[{"hanzi":"我","pinyin":"wǒ","translation":"я"},{"hanzi":"喝","pinyin":"hē","translation":"пить"},{"hanzi":"星雾茶","pinyin":"xíng wǔ chā","translation":"чай"}]}]}"""
        val preview = parsePhraseImport(json, set, db.getTextImportCards())
        assertTrue(preview.issues.toString(), preview.issues.isEmpty())
        assertTrue(preview.newWords.isEmpty())
        db.importPreparedPhrases(set, preview.phrases, "ru", preview.newWords, preview.wordReadings)
        assertEquals("xíngwǔchā", db.getCards(set).single { it.id == user }.pinyin)
        assertEquals(1, db.getCards(set).count { it.hanzi == "星雾茶" })
        val repeated = """{"version":1,"phrases":[{"content":"新雾茶新雾茶。","translation":"Чай, чай.","words":[{"hanzi":"新雾茶","pinyin":"xīn wù chá","translation":"чай"},{"hanzi":"新雾茶","pinyin":"xín wǔ chā","translation":"чай"}],"exercises":[{"type":"SENTENCE_GAP","target":{"hanzi":"新雾茶","pinyin":"xīn wù chá"},"question":"____新雾茶。","correct":"新雾茶","options":["新雾茶","我"]}]}]}"""
        val parsed = parsePhraseImport(repeated, set, db.getTextImportCards())
        assertTrue(parsed.issues.toString(), parsed.issues.isEmpty())
        assertEquals(1, parsed.newWords.size)
        db.importPreparedPhrases(set, parsed.phrases, "ru", parsed.newWords, parsed.wordReadings)
        val new = db.getCards(set).single { it.hanzi == "新雾茶" }
        assertEquals("xínwǔchā", new.pinyin)
        assertTrue("新雾茶\u0000${new.pinyin}" in db.getPhrases(set).single { it.content == "新雾茶新雾茶。" }.cardExerciseData)
    }
}
