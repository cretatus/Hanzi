package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import java.security.MessageDigest

class WordMatchingInstrumentedTest {
    @Test fun chainStepsSettleWordDebtImmediatelyAndChainChipStatusReflectsIt() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Chain step debt ${System.nanoTime()}", "")
            val a = db.addCard(set, "根据", "gēnjù", "согласно", "")
            val b = db.addCard(set, "难免", "nánmiǎn", "неизбежно", "")
            val config = SchedulerConfig(correctAnswersPerCycle = 5, reviewStartingCorrectAnswers = 3)
            val scheduler = CardScheduler(config)
            val now = System.currentTimeMillis()
            fun put(id: Long, debts: List<ExerciseType>, score: Int) {
                val s = db.getScheduledCardsByIds(listOf(id)).single()
                db.saveScheduledCards(listOf(s.copy(status = CardStatus.LEARNING, cycleCorrect = score,
                    difficultUntil = 0, exerciseDebts = debts)))
            }

            put(a, listOf(ExerciseType.SENTENCE_WRITING), 4)
            val drawn = db.recordDrawnPhraseWord(a, emptyList(), 0, scheduler, config, now, emptySet()).first
            assertFalse(ExerciseType.SENTENCE_WRITING in drawn.exerciseDebts)
            assertEquals(CardStatus.REVIEW_WAITING, drawn.status)
            assertEquals(PhraseWordStatus.LEARNED, chainBuiltWordStatus(drawn, now))
            assertTrue(db.loadDebtScenarios().entries.none { it.cardId == a })

            put(a, emptyList(), 3)
            val hinted = db.recordDrawnPhraseWord(a, emptyList(), 1, scheduler, config, now, emptySet()).first
            assertTrue(ExerciseType.SENTENCE_WRITING in hinted.exerciseDebts)
            assertEquals(PhraseWordStatus.DEBT, chainBuiltWordStatus(hinted, now))

            put(a, listOf(ExerciseType.HANZI_TO_TRANSLATION), 4)
            val cleanChoice = db.recordPairWithCorrections(a, a, scheduler, now, allowLearned = true,
                type = ExerciseType.SENTENCE_STEPS, closeStepDebt = true).first { it.cardId == a }
            assertFalse(ExerciseType.HANZI_TO_TRANSLATION in cleanChoice.exerciseDebts)
            assertEquals(CardStatus.REVIEW_WAITING, cleanChoice.status)
            assertEquals(PhraseWordStatus.LEARNED, chainBuiltWordStatus(cleanChoice, now))

            put(a, listOf(ExerciseType.HANZI_TO_TRANSLATION), 2)
            db.recordPairWithCorrections(a, b, scheduler, now, type = ExerciseType.SENTENCE_STEPS)
            val afterError = db.getScheduledCardsByIds(listOf(a)).single()
            assertTrue(afterError.exerciseDebts.isNotEmpty())
            assertEquals(PhraseWordStatus.DEBT, chainBuiltWordStatus(afterError, now))
            val retried = db.recordPairWithCorrections(a, a, scheduler, now, allowLearned = true,
                type = ExerciseType.SENTENCE_STEPS, closeStepDebt = false).first { it.cardId == a }
            assertEquals(afterError.exerciseDebts, retried.exerciseDebts)
            assertEquals(PhraseWordStatus.DEBT, chainBuiltWordStatus(retried, now))

            put(a, emptyList(), 1)
            assertEquals(PhraseWordStatus.LEARNING, chainBuiltWordStatus(db.getScheduledCardsByIds(listOf(a)).single(), now))
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun recentMatchingExpiresByThatCardsExercisesAndSeparatesTypes() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val suffix = System.nanoTime()
            val set = db.createSet("Per-card matching history $suffix", "")
            val word = db.addCard(set, "砸", "zá $suffix", "ударить", "")
            val other = db.addCard(set, "茶", "chá $suffix", "чай", "")
            val ids = listOf(word, other)
            val board = ExerciseHistoryContext(group = "translation-board")
            db.recordAnswer(word, false, exerciseType = ExerciseType.WORD_MATCH.name, history = board)
            db.recordAnswer(word, true, exerciseType = ExerciseType.WORD_MATCH.name, history = board)
            db.clearTrainingPlan()
            repeat(12) { db.recordAnswer(other, true, exerciseType = ExerciseType.HANZI_TO_TRANSLATION.name) }
            assertEquals(mapOf(word to setOf(ExerciseType.WORD_MATCH)), db.recentMatchingTypesByCard(ids))
            assertEquals(1, db.recentCardExercises(word).size)
            assertTrue(word in db.getStandaloneMatchingEligibleIds(ids, ExerciseType.WORD_PINYIN_MATCH))

            db.recordAnswer(word, true, exerciseType = ExerciseType.WORD_PINYIN_MATCH.name)
            assertTrue(word in db.getStandaloneMatchingEligibleIds(ids, ExerciseType.WORD_MATCH))
            repeat(8) { db.recordAnswer(word, true, exerciseType = ExerciseType.HANZI_TO_TRANSLATION.name) }
            db.recordAnswer(word, false, exerciseType = "CHOICE_CONFUSION")
            assertEquals(setOf(ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH), db.recentMatchingTypesByCard(ids)[word])
            db.recordAnswer(word, true, exerciseType = ExerciseType.SENTENCE_ORDER.name)
            assertEquals(mapOf(word to setOf(ExerciseType.WORD_PINYIN_MATCH)), db.recentMatchingTypesByCard(ids))
            assertEquals(10, db.recentCardExercises(word).size)
            db.recordAnswer(word, true, exerciseType = ExerciseType.HANZI_TO_PINYIN.name)
            assertTrue(db.recentMatchingTypesByCard(ids).isEmpty())
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun correctMatchingDoesNotResumePostponedCardBeforeTimer() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Postponed matching ${System.nanoTime()}", "")
            val id = db.addCard(set, "根据", "gēnjù", "согласно", "")
            val now = System.currentTimeMillis()
            for (type in listOf(ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH, ExerciseType.SENTENCE_STEPS)) {
                val before = db.getScheduledCardsByIds(listOf(id)).single()
                db.saveScheduledCards(listOf(before.copy(status = CardStatus.LEARNING, cycleCorrect = 0,
                    difficultUntil = now + 3_600_000L, repairPending = false)))
                val updated = db.recordWordMatchingPair(id, id, CardScheduler(), now, allowLearned = true, exerciseType = type).single()
                assertEquals(0, updated.cycleCorrect)
                assertEquals(now+3_600_000L, updated.difficultUntil)
                assertEquals(0, db.getScheduledCardsByIds(listOf(id)).single().cycleCorrect)
            }
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun distractorsAreLearnedCardsAndLoseBothCardsProgress() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Distractors ${System.nanoTime()}", "")
            val ids = (0..13).map { db.addCard(set, (0x4e00+it).toChar().toString(), "test$it", "unique $it", "") }
            val now = System.currentTimeMillis()
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).map { card ->
                if(card.cardId in ids.drop(6).take(4)) card.copy(status=CardStatus.REVIEW_WAITING,nextReviewAt=now+3600000,reviewIntervalMillis=3600000)
                else card.copy(status=CardStatus.LEARNING,cycleCorrect=3,globalCorrectStreak=3)
            })
            val cards = db.getCardsByIds(ids)
            val board = db.addMatchingDistractors(makeWordMatchingBoard(cards.filter { it.id in ids.take(6) }),cards,false,2)
            assertEquals(8,board.leftOrder.size)
            val learned = learnedMatchingWordIds(db.getScheduledCardsByIds(board.displayIds),now)
            assertTrue(learned.containsAll(board.displayIds.toSet()-board.wordOrder.toSet()))
            val left = board.leftOrder.first { it !in board.wordOrder }
            val right = board.rightOrder.first { it !in board.wordOrder }
            for(type in listOf(ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH,ExerciseType.SENTENCE_STEPS)) {
                db.saveScheduledCards(db.getScheduledCardsByIds(listOf(left,right)).map {
                    it.copy(status=if(it.cardId==left) CardStatus.LEARNING else CardStatus.REVIEW_WAITING,
                        cycleCorrect=if(it.cardId==left) 4 else 0,globalCorrectStreak=10,
                        nextReviewAt=if(it.cardId==right) now+3600000 else 0,totalErrors=0,cycleErrors=0)
                })
                val before = db.getScheduledCardsByIds(listOf(left,right))
                val counts = matchingCycleCorrectCounts(before,5,now)
                val wasLearned = learnedMatchingWordIds(before,now)
                assertEquals(3,pendingMatchingCount(left,counts,wasLearned,5,left to right))
                assertEquals(3,pendingMatchingCount(right,counts,wasLearned,5,left to right))
                assertEquals(-3,WordMatchingBoard(listOf(left,right),listOf(right,left))
                    .answerWithBalance(left,right,counts,wasLearned).balance)
                assertEquals(-3,sequentialPhraseBalanceEvent(left,right,counts,wasLearned).change)
                val changed = db.recordWordMatchingPair(left,right,CardScheduler(),now,exerciseType=type)
                assertEquals(2,changed.size)
                assertTrue(changed.all { it.status==CardStatus.LEARNING && it.cycleCorrect==3 && it.globalCorrectStreak==0 && it.nextReviewAt==0L })
                assertTrue(db.loadDeferredDrillQueue().stackFailures.containsAll(listOf(left,right)))
                val repeated = db.recordWordMatchingPair(left,right,CardScheduler(),now,exerciseType=type)
                assertTrue(repeated.all { it.cycleCorrect==2 && it.totalErrors==2 })
                assertTrue(listOf(left,right).all { id -> db.getCardLearningDetails(id).exerciseStats.any { it.exerciseType==type.name && it.errors==2 } })
                val custom = SchedulerConfig(correctAnswersPerCycle=7,reviewStartingCorrectAnswers=4)
                db.saveScheduledCards(repeated.map { it.copy(status=if(it.cardId==left) CardStatus.LEARNING else CardStatus.REVIEW_WAITING,
                    cycleCorrect=1,nextReviewAt=if(it.cardId==right) now+3600000 else 0) })
                val customStates = db.getScheduledCardsByIds(listOf(left,right))
                assertEquals(4,pendingMatchingCount(right,matchingCycleCorrectCounts(customStates,7,now,4),
                    learnedMatchingWordIds(customStates,now),7,left to right,4))
                val customResult = db.recordWordMatchingPair(left,right,CardScheduler(custom),now,exerciseType=type).associateBy { it.cardId }
                assertEquals(0,customResult.getValue(left).cycleCorrect)
                assertEquals(4,customResult.getValue(right).cycleCorrect)
                assertEquals(0,db.recordWordMatchingPair(left,right,CardScheduler(custom),now,exerciseType=type).first { it.cardId==left }.cycleCorrect)
            }
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun matchingBalanceAndLegacyFieldsSurviveSerializationAndRemapping() {
        val initial = WordMatchingBoard(listOf(1L, 2L), listOf(2L, 1L))
            .answerWithBalance(1, 2, mapOf(1L to 3, 2L to 2))
            .answerWithBalance(1, 1, emptyMap())
        val restored = checkNotNull(parseMatchingBoard(matchingBoardJson(initial)))
        assertEquals(initial, restored)
        assertEquals(-1, restored.balance)
        val mapped = checkNotNull(restored.remap { it + 20 })
        assertEquals(-1, checkNotNull(parseMatchingBoard(matchingBoardJson(mapped))).balance)
        val oldJson = JSONObject().put("words", org.json.JSONArray(listOf(1L, 2L)))
            .put("translations", org.json.JSONArray(listOf(1L, 2L)))
            .put("matched", org.json.JSONArray(listOf(1L))).toString()
        val legacy = checkNotNull(parseMatchingBoard(oldJson))
        assertTrue(legacy.balanceHistoryIncomplete)
        assertEquals(0, legacy.balance)
    }

    @Test fun standaloneMatchingRequiresLatestCorrectAnswerFromAnotherExercise() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Matching eligibility ${System.nanoTime()}", "")
            val ids = (0..8).map { db.addCard(set, "测试$it", "test", "проверка $it", "") }
            fun answer(index: Int, correct: Boolean, type: String = "HANZI_TO_TRANSLATION") =
                db.recordAnswer(ids[index], correct, exerciseType = type)
            answer(1, true)
            answer(2, true); answer(2, false)
            answer(3, true); answer(3, true, "WORD_MATCH")
            answer(4, true, "WORD_MATCH"); answer(4, true)
            answer(5, false, "WORD_MATCH"); answer(5, true, "SENTENCE_ORDER")
            answer(6, true); answer(6, false, "WORD_MATCH")
            answer(7, true, "")
            answer(8, false); answer(8, true, "WRITE_HANZI")
            // Timestamps may coincide: answer insertion order must resolve the tie.
            sql.execSQL("UPDATE training_answers SET answered_at = 123 WHERE card_id IN (${ids.joinToString(",")})")
            assertEquals(setOf(ids[1], ids[4], ids[5], ids[8]), db.getStandaloneMatchingEligibleIds(ids))
            assertEquals(setOf(ids[1], ids[2], ids[4], ids[5], ids[8]), db.getPhraseMatchingPreferredIds(ids))
            assertTrue(db.getPhraseMatchingPreferredIds(emptyList()).isEmpty())
            assertTrue(db.getStandaloneMatchingEligibleIds(emptyList()).isEmpty())
            answer(1, true, "WORD_MATCH")
            assertFalse(ids[1] in db.getStandaloneMatchingEligibleIds(ids))
            assertFalse(ids[1] in db.getPhraseMatchingPreferredIds(ids))
            answer(1, false, "HANZI_TO_PINYIN")
            assertFalse(ids[1] in db.getStandaloneMatchingEligibleIds(ids))
            assertTrue(ids[1] in db.getPhraseMatchingPreferredIds(ids))
            answer(1, false, "WORD_PINYIN_MATCH")
            assertFalse(ids[1] in db.getPhraseMatchingPreferredIds(ids))
            answer(1, true, "HANZI_TO_PINYIN")
            assertTrue(ids[1] in db.getStandaloneMatchingEligibleIds(ids))
            assertTrue(ids[1] in db.getPhraseMatchingPreferredIds(ids))
        } finally {
            // Roll back the fixture; no full export/import or user data changes.
            sql.endTransaction()
            db.close()
        }
    }
    @Test fun pairAccountingTimersPauseAndBackupRemapAreAtomic() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val name = "Match persistence ${System.nanoTime()}"
            val set = db.createSet(name, "")
            val ids = listOf("猫", "狗", "马", "鱼").mapIndexed { n, word -> db.addCard(set, word, "test", "match $n", "") }
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).map { it.copy(status = CardStatus.LEARNING, cycleCorrect = 4, globalCorrectStreak = 4, totalCorrect = 4) })
            val scheduler = CardScheduler()
            var board = WordMatchingBoard(ids, ids.reversed())
            val before = db.getDashboardStats().total.exercises
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, ids, 0, board))
            db.recordWordMatchingPair(ids[0], ids[1], scheduler, System.currentTimeMillis(), TrainingSession(ExerciseType.WORD_MATCH, ids, 0, board))
            ids.take(2).forEach { id ->
                val details = db.getCardLearningDetails(id)
                assertEquals(3, details.schedule.cycleCorrect)
                assertEquals(0, details.schedule.globalCorrectStreak)
                assertEquals(4, details.schedule.totalCorrect)
                assertEquals(1, details.exerciseStats.single { it.exerciseType == "WORD_MATCH" }.errors)
            }
            assertEquals(before + 1, db.getDashboardStats().total.exercises)
            board = board.answer(ids[2], ids[2])
            db.recordWordMatchingPair(ids[2], ids[2], scheduler, System.currentTimeMillis(), TrainingSession(ExerciseType.WORD_MATCH, ids, 1, board))
            assertEquals(CardStatus.REVIEW_WAITING, db.getCardLearningDetails(ids[2]).schedule.status)
            assertEquals(before + 2, db.getDashboardStats().total.exercises)
            val attempts = db.getDashboardStats().total.exercises
            assertTrue(runCatching { db.recordWordMatchingPair(ids[2], ids[2], scheduler, System.currentTimeMillis(), TrainingSession(ExerciseType.WORD_MATCH, ids, 2, board)) }.isFailure)
            assertEquals(attempts, db.getDashboardStats().total.exercises)
            val snapshot = db.exportProgressSnapshot()
            assertEquals(28, JSONObject(snapshot).getInt("version"))
            db.importProgressSnapshot(snapshot)
            val restoredSet = db.getSets().single { it.name == name }
            val restored = db.getCards(restoredSet.id)
            val restoredBoard = db.getTrainingSession()!!.matchingBoard!!
            assertEquals(ids.size, restoredBoard.wordOrder.size)
            assertEquals(listOf("马"), restored.filter { it.id in restoredBoard.matched }.map { it.hanzi })
            assertEquals(listOf("猫", "狗", "马", "鱼"), restoredBoard.wordOrder.map { id -> restored.single { it.id == id }.hanzi })
            assertEquals(attempts, db.getDashboardStats().total.exercises)
            // Old backups do not contain either new column and still restore with defaults.
            val pausedMain = db.getTrainingSession()
            db.recordWordMatchingPair(restoredBoard.wordOrder.first(), restoredBoard.wordOrder.first(), scheduler, System.currentTimeMillis())
            assertEquals(pausedMain, db.getTrainingSession()) // Local answers never overwrite the main board.
            val old = JSONObject(baseline).put("version", 14)
            listOf("training_session" to "matching_state", "training_answers" to "attempt_key").forEach { (table, column) ->
                val rows = old.getJSONObject("tables").getJSONArray(table)
                for (i in 0 until rows.length()) rows.getJSONObject(i).remove(column)
            }
            db.importProgressSnapshot(old.toString())
            assertTrue(db.getTrainingSession()?.matchingBoard == null)
        } finally { db.importProgressSnapshot(baseline); db.close() }
    }

    @Test fun schema43UpgradeOnlyAddsFieldsAndPreservesPhraseAndWordProgress() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var db = HanziDatabase(context)
        val baseline = db.exportProgressSnapshot()
        try {
            val hsk = db.getSets().first { it.name == "HSK-1" }
            val card = db.getCards(hsk.id).first()
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(card.id)).map { it.copy(status = CardStatus.LEARNING, cycleCorrect = 3) })
            val phrase = db.getPhrases(hsk.id).first()
            db.recordPhraseAnswer(phrase.id, true)
            db.recordSentenceOrderAnswer(phrase.id, true, true)
            val tables = listOf("dictionary_phrases", "dictionary_phrase_cards", "phrase_learning_progress", "phrase_order_progress", "card_scheduler", "card_progress")
            fun digest(table: String): String {
                val hash = MessageDigest.getInstance("SHA-256")
                db.readableDatabase.rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { cursor ->
                    while (cursor.moveToNext()) for (i in 0 until cursor.columnCount) hash.update((cursor.getString(i).orEmpty() + "\u0000").toByteArray())
                }
                return hash.digest().joinToString("") { "%02x".format(it) }
            }
            val before = tables.associateWith(::digest)
            db.writableDatabase.execSQL("DROP VIEW training_attempts")
            db.writableDatabase.execSQL("DROP VIEW dictionary_attempts")
            db.writableDatabase.execSQL("ALTER TABLE training_session DROP COLUMN matching_state")
            db.writableDatabase.execSQL("ALTER TABLE training_answers DROP COLUMN attempt_key")
            db.writableDatabase.version = 43
            db.close()
            db = HanziDatabase(context)
            assertEquals(58, db.readableDatabase.version)
            tables.forEach { assertEquals("Changed $it", before.getValue(it), digest(it)) }
            assertEquals(3, db.getCardLearningDetails(card.id).schedule.cycleCorrect)
            db.getDashboardStats() // Views exist after upgrade as well as after a fresh install.
        } finally { db.importProgressSnapshot(baseline); db.close() }
    }
}
