package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class PhraseMatchingInstrumentedTest {
    @Test fun fillerEligibilityUsesLastSuccessfulAnswerNotLastAttempt() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Filler latest success", "")
            val a = db.addCard(set,"测试甲","jiǎ","первый","")
            val b = db.addCard(set,"测试乙","yǐ","второй","")
            val c = db.addCard(set,"测试丙","bǐng","третий","")
            db.recordAnswer(a,true,exerciseType=ExerciseType.WORD_MATCH.name)
            db.recordAnswer(a,false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            db.recordAnswer(b,true,exerciseType=ExerciseType.WORD_PINYIN_MATCH.name)
            db.recordAnswer(b,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            assertEquals(setOf(a), db.getPhraseMatchingExcludedIds(listOf(a,b,c)))
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun wordDrillSettingAndSessionKeepRequiredWordsAndRepeatedDrillIds() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            db.saveTrainingSettings(TrainingSettings(0, 20, wordExercisesAfterMatching = false))
            assertFalse(db.getTrainingSettings()!!.wordExercisesAfterMatching)
            val settings = JSONObject(db.exportProgressSnapshot()).getJSONObject("tables").getJSONArray("application_settings")
            assertTrue((0 until settings.length()).any { settings.getJSONObject(it).optString("key") == "word_exercises_after_matching" && settings.getJSONObject(it).getString("value") == "0" })
            val set = db.createSet("Drill persistence", "")
            val outside = db.createSet("Learned filler outside local programme", "")
            val learned = db.addCard(outside, "测试已学", "test", "выученный добор", "")
            db.saveScheduledCards(listOf(ScheduledCard(learned, CardStatus.MASTERED)))
            assertFalse(db.getLocalScheduledTrainingCards(set).any { it.cardId == learned })
            assertTrue(db.getLocalScheduledTrainingCards(set, includeLearned = true).any { it.cardId == learned })
            val ids = listOf("测试猫", "测试狗", "测试鱼").map { db.addCard(set, it, "test", it, "") }
            val queue = PhraseMatchingQueue(ids.take(2), remainingIds = emptyList(), requiredIds = ids.take(1),
                drillRemainingIds = listOf(ids[2], ids[2]))
            val session = TrainingSession(ExerciseType.SENTENCE_ORDER, ids.take(1), 2,
                WordMatchingBoard(ids.take(2), ids.take(2), ids.take(2).toSet()), queue, 123)
            db.saveTrainingSession(session)
            assertEquals(session, db.getTrainingSession())
            val mapped = queue.remap { it + 100 }!!
            assertEquals(listOf(ids[2] + 100, ids[2] + 100), mapped.drillRemainingIds)
            val legacy = parsePhraseMatchingQueue("""{"phraseWords":[1,2],"remaining":[2],"shown":[1]}""")!!
            assertEquals(listOf(1L, 2L), legacy.requiredIds)
            assertNull(legacy.drillRemainingIds)
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun masteryNeedsLearnedWordsAndOmissionNeedsTenLatestRealCorrectAnswers() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Learned phrase words fixture", "")
            val cat = db.addCard(set, "测试猫", "māo", "кот", "")
            val dog = db.addCard(set, "测试狗", "gǒu", "собака", "")
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "learned-words", number = 1,
                content = "测试猫测试狗。", pinyin = "", translation = "", construction = ""), listOf(cat, dog))
            val now = System.currentTimeMillis()
            fun status(id: Long, status: CardStatus, timer: Long = 0) {
                db.saveScheduledCards(db.getScheduledCardsByIds(listOf(id)).map { it.copy(status = status, nextReviewAt = timer, globalCorrectStreak = 99) })
            }
            fun pending() = db.getPhraseTrainingPhrases(set, userTextsOnly = true, includeWithoutFullAssembly = true).any { it.id == phrase }
            db.recordSentenceOrderAnswer(phrase, true, true)
            status(cat, CardStatus.MASTERED)
            assertTrue(pending())
            assertTrue(db.getLearnedPhraseIds(listOf(phrase)).isEmpty())
            status(dog, CardStatus.REVIEW_WAITING, now + 100000)
            assertFalse(pending())
            assertEquals(setOf(phrase), db.getLearnedPhraseIds(listOf(phrase)))
            status(dog, CardStatus.REVIEW_WAITING, now - 1)
            assertTrue(pending())
            status(dog, CardStatus.LEARNING)
            assertTrue(pending())
            assertEquals(setOf(cat), db.getLearnedWordIdsForPhraseMatching(listOf(cat))) // No history is required.
            db.recordAnswer(cat, true, exerciseType = ExerciseType.SENTENCE_ORDER.name)
            assertEquals(setOf(cat), db.getLearnedWordIdsForPhraseMatching(listOf(cat)))
            db.recordAnswer(cat, false, exerciseType = ExerciseType.WORD_PINYIN_MATCH.name)
            assertEquals(setOf(cat), db.getLearnedWordIdsForPhraseMatching(listOf(cat))) // Only the scheduler status matters.
            status(cat, CardStatus.LEARNING)
            assertTrue(db.getLearnedWordIdsForPhraseMatching(listOf(cat)).isEmpty())
            status(cat, CardStatus.REVIEW_WAITING, now - 1)
            assertTrue(db.getLearnedWordIdsForPhraseMatching(listOf(cat)).isEmpty())
            status(cat, CardStatus.REVIEW_WAITING, now + 100000)
            assertEquals(setOf(cat), db.getLearnedWordIdsForPhraseMatching(listOf(cat)))
            assertTrue(phrase in db.getFullAssemblyPhraseIds()) // Losing word mastery does not erase assembly progress.
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun newFillersHistoryAndBothMatchingTypesKeepEligibilityAndProgressConsistent() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Fillers fixture", "")
            val a = db.addCard(set, "测试猫", "māo", "кот", "")
            val b = db.addCard(set, "测试狗", "gǒu", "собака", "")
            assertEquals(CardStatus.NEW, db.getScheduledCardsByIds(listOf(a)).single().status)
            db.recordMatchingPresentation(listOf(a))
            assertTrue(db.getMatchingLastSeen(listOf(a)).getValue(a) > 0)
            assertEquals(CardStatus.NEW, db.getScheduledCardsByIds(listOf(a)).single().status)
            val scheduler = CardScheduler()
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(a, b)).map(scheduler::beginCycle))
            db.recordAnswer(a, true, exerciseType = ExerciseType.SENTENCE_ORDER.name)
            assertTrue(a in db.getStandaloneMatchingEligibleIds(listOf(a, b)))
            val result = db.recordWordMatchingPair(a, a, scheduler, System.currentTimeMillis(), exerciseType = ExerciseType.WORD_PINYIN_MATCH)
            assertEquals(1, result.single().cycleCorrect)
            assertFalse(a in db.getStandaloneMatchingEligibleIds(listOf(a), ExerciseType.WORD_PINYIN_MATCH))
            assertTrue(a in db.getStandaloneMatchingEligibleIds(listOf(a), ExerciseType.WORD_MATCH))
            db.recordAnswer(a, true, exerciseType = ExerciseType.HANZI_TO_TRANSLATION.name)
            assertTrue(a in db.getStandaloneMatchingEligibleIds(listOf(a)))
            val failed = db.recordWordMatchingPair(a, b, scheduler, System.currentTimeMillis(), exerciseType = ExerciseType.WORD_PINYIN_MATCH)
            assertTrue(failed.all { it.cycleCorrect == 0 && it.totalErrors == 1 })
            assertTrue(db.getStandaloneMatchingEligibleIds(listOf(a, b)).isEmpty())
            val board = WordMatchingBoard(listOf(a, b), listOf(b, a))
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_PINYIN_MATCH, listOf(a), 0, board))
            assertEquals(ExerciseType.WORD_PINYIN_MATCH, db.getTrainingSession()!!.exerciseType)
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun followupStorageKeepsUsedFillersAndChoosesOneActiveWordRepresentative() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = HanziDatabase(context)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("No repeats fixture", "")
            val first = db.addCard(set, "一定", "yídìng", "определённо", "")
            val second = db.addCard(set, "一定", "yīdìng", "обязательно", "")
            val filler = db.addCard(set, "猫", "māo", "кот", "")
            val phrase = DictionaryPhrase(setId = set, textKey = "fixture", number = 1, content = "一定。",
                pinyin = "", translation = "", construction = "", linkedCardIds = listOf(first, second))
            assertEquals(listOf(second), db.getPhraseMatchingCards(phrase, listOf("一定"), 1, setOf(second), "ru").map { it.id })
            val board = WordMatchingBoard(listOf(first, filler), listOf(filler, first))
            val queue = PhraseMatchingQueue(listOf(first, second)).start(board)
            val session = TrainingSession(ExerciseType.WORD_MATCH, emptyList(), 0, board, queue)
            db.saveTrainingSession(session)
            assertEquals(queue, db.getTrainingSession()!!.phraseMatchingQueue)
            assertEquals(queue, parsePhraseMatchingQueue(matchingBoardJson(board, queue)))
            val old = JSONObject(matchingBoardJson(board, queue)).apply { remove("shown") }.toString()
            assertEquals(listOf(first), parsePhraseMatchingQueue(old)!!.shownIds)
            assertEquals(listOf(first, second, filler).toSet(), db.getCards(set).map { it.id }.toSet())
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun migrationSettingsLearnedErrorsAndFollowupBackupPreserveProgress() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var db = HanziDatabase(context)
        val baseline = db.exportProgressSnapshot()
        try {
            val name = "Phrase matching data ${System.nanoTime()}"
            val set = db.createSet(name, "")
            val ids = listOf("猫", "狗", "牛", "羊", "鸟", "鱼").mapIndexed { n, word -> db.addCard(set, word, "test", "значение$n", "") }
            val now = System.currentTimeMillis()
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).map {
                it.copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = now + 1000000, reviewIntervalMillis = 1000000,
                    globalCorrectStreak = 5, totalCorrect = 5)
            })
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "test", number = 1, content = "猫狗牛羊鸟鱼。",
                pinyin = "", translation = "test", construction = ""), ids)
            db.recordPhraseAnswer(phrase, true)
            val wordsBefore = db.getScheduledCardsByIds(ids)
            val phrasesBefore = db.getPhrases(set)
            db.writableDatabase.execSQL("ALTER TABLE training_settings DROP COLUMN match_words_after_phrase")
            db.writableDatabase.version = 44
            db.close()
            db = HanziDatabase(context)
            assertEquals(58, db.readableDatabase.version)
            assertEquals(wordsBefore, db.getScheduledCardsByIds(ids))
            assertEquals(phrasesBefore, db.getPhrases(set))
            assertEquals(1, db.getPhraseLearningStreaks()[phrase])
            db.saveTrainingSettings(TrainingSettings(0, 7, matchWordsAfterPhrase = false))
            assertFalse(db.getTrainingSettings()!!.matchWordsAfterPhrase)
            var board = WordMatchingBoard(ids.take(4), ids.take(4).reversed())
            val queue = PhraseMatchingQueue(ids).start(board)
            fun session() = TrainingSession(ExerciseType.WORD_MATCH, emptyList(), 0, board, queue)
            db.saveTrainingSession(session())
            board = board.answer(ids[0], ids[0])
            db.recordWordMatchingPair(ids[0], ids[0], CardScheduler(), now, session(), allowLearned = true)
            assertEquals(wordsBefore[0].nextReviewAt, db.getCardLearningDetails(ids[0]).schedule.nextReviewAt)
            val attempts = db.getDashboardStats().total.exercises
            db.recordWordMatchingPair(ids[1], ids[2], CardScheduler(), now, session(), allowLearned = true)
            ids.slice(1..2).forEach {
                val schedule = db.getCardLearningDetails(it).schedule
                assertEquals(CardStatus.LEARNING, schedule.status)
                assertEquals(3, schedule.cycleCorrect)
                assertEquals(1, schedule.totalErrors)
            }
            assertEquals(attempts + 1, db.getDashboardStats().total.exercises)
            assertTrue(db.getAvailableTrainingCardIds(7).containsAll(ids.slice(1..2)))
            assertTrue(db.getScheduledTrainingCards(7).map { it.cardId }.containsAll(ids.slice(1..2)))
            assertEquals(1, db.getPhraseLearningStreaks()[phrase])
            val snapshot = db.exportProgressSnapshot()
            assertEquals(28, JSONObject(snapshot).getInt("version"))
            db.importProgressSnapshot(snapshot)
            val restored = db.getSets().single { it.name == name }
            val cards = db.getCards(restored.id).associateBy { it.id }
            val pause = db.getTrainingSession()!!
            assertTrue(pause.roundCardIds.isEmpty())
            assertEquals(listOf("猫"), pause.matchingBoard!!.matched.map { cards.getValue(it).hanzi })
            assertEquals(listOf("鸟", "鱼"), pause.phraseMatchingQueue!!.remainingIds.map { cards.getValue(it).hanzi })
            assertFalse(db.getTrainingSettings()!!.matchWordsAfterPhrase)
            val old = JSONObject(snapshot).put("version", 15)
            val rows = old.getJSONObject("tables").getJSONArray("training_settings")
            for (i in 0 until rows.length()) rows.getJSONObject(i).remove("match_words_after_phrase")
            db.importProgressSnapshot(old.toString())
            assertTrue(db.getTrainingSettings()!!.matchWordsAfterPhrase)
        } finally { db.importProgressSnapshot(baseline); db.close() }
    }
}
