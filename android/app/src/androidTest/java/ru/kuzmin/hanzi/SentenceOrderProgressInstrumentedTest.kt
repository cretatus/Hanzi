package ru.kuzmin.hanzi

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.CardScheduler
import ru.kuzmin.hanzi.training.PhraseVocabulary
import ru.kuzmin.hanzi.training.SchedulerConfig
import ru.kuzmin.hanzi.training.SentenceOrderTask
import ru.kuzmin.hanzi.training.choosePhraseExercise
import ru.kuzmin.hanzi.training.makeSentenceOrderTask
import ru.kuzmin.hanzi.training.phraseAssemblyWords

class SentenceOrderProgressInstrumentedTest {
    @Test fun cleanChainEqualsFullAssemblyForPhraseLearnedness() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Chain learned phrase ${System.nanoTime()}", "")
            val hanzi = listOf("我", "想", "喝", "茶")
            val ids = hanzi.map { db.addCard(set, it, "p$it", "перевод $it", "") }
            db.savePhrase(DictionaryPhrase(setId = set, textKey = "chain-learned", number = 1,
                content = "我想喝茶", pinyin = "", translation = "Я хочу пить чай", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "我想喝茶", orderingTokens = hanzi))),
                ids)
            val phrase = db.getPhrases(set).single()
            val config = SchedulerConfig()
            val scheduler = CardScheduler(config)
            val now = System.currentTimeMillis()
            db.saveScheduledCards(ids.map { id ->
                db.getScheduledCardsByIds(listOf(id)).single().copy(status = CardStatus.REVIEW_WAITING, nextReviewAt = now + 3_600_000L)
            })
            val steps = ids.map { id ->
                val card = db.getCardsByIds(listOf(id)).single()
                SequentialPhraseStep(card, listOf(card))
            }
            val q = TrainingQuestion(steps.first().target, ExerciseType.SENTENCE_STEPS, phrase.translation,
                phrase.content, emptyList(), phrase = phrase, sequentialSteps = steps, sequentialAudioPrompt = true)
            fun commit(type: ExerciseType, sequentialErrors: Boolean, phraseSet: Long?) {
                db.recordTrainingAnswer(TrainingAnswer(question = q.copy(type = type, sequentialAudioPrompt = type == ExerciseType.SENTENCE_STEPS),
                    exerciseType = type, selected = q.correctAnswer, ok = true, correctCredit = 1, neutralWriting = false,
                    skippedWriting = false, now = now, previousStates = db.getScheduledCardsByIds(ids).associateBy { it.cardId },
                    activeIds = ids, isWordDrill = false, voluntaryReview = false, phraseTrainingSetId = phraseSet,
                    phraseInterludeKey = "chain-learned", coverPhraseCycle = false, correctionAttempt = false,
                    keyboardEnabled = true, sequentialErrors = sequentialErrors, sequentialDebtWords = emptySet(),
                    sequentialSuccessfulIds = ids.toSet(), writingStrokeCount = null, assemblyQuestionCycle = 0L,
                    history = ExerciseHistoryContext(phrase), admitNewPhraseWords = false), scheduler, config)
            }

            db.recordSentenceOrderAnswer(phrase.id, false, true)
            assertTrue(db.getLearnedPhraseIds(listOf(phrase.id)).isEmpty())

            commit(ExerciseType.SENTENCE_STEPS, sequentialErrors = true, phraseSet = set)
            assertTrue(db.getLearnedPhraseIds(listOf(phrase.id)).isEmpty())

            db.recordSentenceOrderAnswer(phrase.id, true, false)
            val levelBefore = db.getSentenceOrderLevels()[phrase.id]
            commit(ExerciseType.SENTENCE_STEPS, sequentialErrors = false, phraseSet = set)
            assertEquals(levelBefore, db.getSentenceOrderLevels()[phrase.id])
            assertEquals(setOf(phrase.id), db.getLearnedPhraseIds(listOf(phrase.id)))

            db.recordSentenceOrderAnswer(phrase.id, false, true)
            assertTrue(db.getLearnedPhraseIds(listOf(phrase.id)).isEmpty())
            commit(ExerciseType.SENTENCE_WRITING, sequentialErrors = false, phraseSet = null)
            assertEquals(setOf(phrase.id), db.getLearnedPhraseIds(listOf(phrase.id)))
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun keyboardPhraseHintPenalizesAndDebtsOnlyHintedWordAndProjectsBeforeCommit() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Keyboard hint debt ${System.nanoTime()}", "")
            val daoId = db.addCard(set, "到", "dào", "до", "")
            val xueId = db.addCard(set, "学", "xué", "учиться", "")
            db.savePhrase(DictionaryPhrase(setId = set, textKey = "kb-hint", number = 1,
                content = "到学。", pinyin = "", translation = "До учиться", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "到学", orderingTokens = listOf("到", "学")))),
                listOf(daoId, xueId))
            val phrase = db.getPhrases(set).single()
            val config = SchedulerConfig(correctAnswersPerCycle = 5, reviewStartingCorrectAnswers = 3)
            val scheduler = CardScheduler(config)
            val dao0 = db.getScheduledCardsByIds(listOf(daoId)).single().copy(status = CardStatus.LEARNING, cycleCorrect = 4)
            val xue0 = db.getScheduledCardsByIds(listOf(xueId)).single().copy(status = CardStatus.LEARNING, cycleCorrect = 2)
            db.saveScheduledCards(listOf(dao0, xue0))
            val task = SentenceOrderTask(listOf("到", "学"), setOf(0, 1), listOf("0|到", "1|学"), "到学")
            val q = TrainingQuestion(db.getCardsByIds(listOf(daoId)).single(), ExerciseType.KEYBOARD_PHRASE,
                phrase.translation, "到 学", emptyList(), phrase = phrase, sentenceOrderTask = task)
            val now = System.currentTimeMillis()
            db.recordTrainingAnswer(TrainingAnswer(question = q, exerciseType = q.type,
                selected = q.correctAnswer, ok = true, correctCredit = 1, neutralWriting = false,
                skippedWriting = false, now = now, previousStates = mapOf(daoId to dao0, xueId to xue0),
                activeIds = listOf(daoId, xueId), isWordDrill = false, voluntaryReview = false,
                phraseTrainingSetId = set, phraseInterludeKey = "test-kb-hint", coverPhraseCycle = false,
                correctionAttempt = false, keyboardEnabled = true, sequentialErrors = false,
                sequentialDebtWords = emptySet(), sequentialSuccessfulIds = emptySet(), writingStrokeCount = null,
                assemblyQuestionCycle = 0L, history = ExerciseHistoryContext(phrase), admitNewPhraseWords = false,
                keyboardPhraseHintedWords = setOf("到")), scheduler, config)

            val states = db.getScheduledCardsByIds(listOf(daoId, xueId)).associateBy { it.cardId }
            val hinted = states.getValue(daoId)
            assertEquals(CardStatus.LEARNING, hinted.status)
            assertEquals(3, hinted.cycleCorrect)
            assertTrue(ExerciseType.KEYBOARD_PHRASE in hinted.exerciseDebts)
            assertTrue(db.readTrainingReviewList(false).any { it.cardId == daoId })
            assertTrue(db.loadDebtScenarios().entries.any { it.cardId == daoId && it.type == ExerciseType.KEYBOARD_PHRASE })
            assertFalse(ExerciseType.KEYBOARD_PHRASE in states.getValue(xueId).exerciseDebts)
            assertEquals(3, states.getValue(xueId).cycleCorrect)

            val learnedTimer = db.getScheduledCardsByIds(listOf(daoId)).single().copy(
                status = CardStatus.REVIEW_WAITING, cycleCorrect = 0, nextReviewAt = now + 3_600_000L,
                reviewIntervalMillis = 3_600_000L, exerciseDebts = emptyList())
            db.saveScheduledCards(listOf(learnedTimer))
            val storedBefore = db.getScheduledCardsByIds(listOf(daoId)).single()
            val projected = db.headerAnswerStates(
                HeaderAnswer(q, q.correctAnswer, phraseOnly = true, hintedWords = setOf("到")), config, now).second.getValue(daoId)
            assertEquals(CardStatus.LEARNING, projected.status)
            assertEquals(0L, projected.nextReviewAt)
            assertEquals(3, projected.cycleCorrect)
            assertTrue(ExerciseType.KEYBOARD_PHRASE in projected.exerciseDebts)
            assertEquals(storedBefore, db.getScheduledCardsByIds(listOf(daoId)).single())
        } finally { sql.endTransaction(); db.close() }
    }
    @Test fun phraseNewWordLimitCountsDistinctWordsAndOnlyAnsweredGapsStartLearning() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val suffix = System.nanoTime()
            val set = db.createSet("New words in phrases $suffix", "")
            val known = db.addCard(set, "甲", "jiǎ $suffix", "первый", "")
            val gap = db.addCard(set, "乙", "yǐ $suffix", "второй", "")
            val fixed = db.addCard(set, "丙", "bǐng $suffix", "третий", "")
            db.savePhrase(DictionaryPhrase(setId = set, textKey = "word-limit", number = 1,
                content = "甲乙甲乙丙。", pinyin = "", translation = "Порядок", construction = ""),
                listOf(known, gap, fixed))
            val phrase = db.getPhrases(set).single()
            val card = db.getCardsByIds(listOf(known)).single()
            val config = SchedulerConfig()
            val scheduler = CardScheduler(config)
            val knownState = scheduler.beginCycle(db.getScheduledCardsByIds(listOf(known)).single())
            db.saveScheduledCards(listOf(knownState))
            assertNull(phraseAssemblyWords(phrase, PhraseVocabulary(listOf("甲"))))
            assertNull(phraseAssemblyWords(phrase, PhraseVocabulary(listOf("甲"), 1)))
            val vocabulary = PhraseVocabulary(listOf("甲"), 2)
            val words = checkNotNull(phraseAssemblyWords(phrase, vocabulary))
            assertEquals(listOf("甲", "乙", "甲", "乙", "丙"), words)
            assertEquals(listOf("甲"), vocabulary.distractorWords)

            val task = SentenceOrderTask(words, setOf(1, 3), emptyList(), phrase.content)
            val q = TrainingQuestion(card, ExerciseType.KEYBOARD_PHRASE, phrase.translation,
                "乙 | 乙", emptyList(), phrase = phrase, sentenceOrderTask = task)
            val answer = TrainingAnswer(question = q, exerciseType = q.type,
                selected = q.correctAnswer, ok = true, correctCredit = 1, neutralWriting = false,
                skippedWriting = false, now = 100L, previousStates = mapOf(known to knownState),
                activeIds = listOf(known), isWordDrill = false, voluntaryReview = false,
                phraseTrainingSetId = set, phraseInterludeKey = "test-word-limit", coverPhraseCycle = false,
                correctionAttempt = false, keyboardEnabled = true, sequentialErrors = false,
                sequentialDebtWords = emptySet(), sequentialSuccessfulIds = emptySet(), writingStrokeCount = null,
                assemblyQuestionCycle = 0L, history = ExerciseHistoryContext(phrase), admitNewPhraseWords = true)
            db.recordTrainingAnswer(answer, scheduler, config)
            val after = db.getScheduledCardsByIds(listOf(gap, fixed)).associateBy { it.cardId }
            assertEquals(CardStatus.LEARNING, after.getValue(gap).status)
            assertEquals(1, after.getValue(gap).cycleCorrect)
            assertEquals(CardStatus.NEW, after.getValue(fixed).status)
            assertEquals(words, phraseAssemblyWords(phrase, PhraseVocabulary(listOf("甲", "乙"), 1)))

            val translation = q.copy(type = ExerciseType.SENTENCE_TRANSLATION, sentenceOrderTask = null)
            db.recordTrainingAnswer(answer.copy(question = translation, exerciseType = translation.type, phraseTrainingSetId = null),
                scheduler, config)
            assertEquals(CardStatus.NEW, db.getScheduledCardsByIds(listOf(fixed)).single().status)
        } finally {
            sql.endTransaction()
            db.close()
        }
    }

    @Test fun drawingAndKeyboardCanRotateBeforeBoostsAndKeyboardProgressPersists() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Phrase keyboard before assembly ${System.nanoTime()}", "")
            val first = db.addCard(set, "好", "hǎo", "хороший", "")
            val second = db.addCard(set, "人", "rén", "человек", "")
            val phraseId = db.savePhrase(DictionaryPhrase(setId = set, textKey = "early-keyboard",
                number = 1, content = "好人", pinyin = "hǎo rén", translation = "хороший человек", construction = ""),
                listOf(first, second))
            val candidates = listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS,
                ExerciseType.SENTENCE_WRITING, ExerciseType.KEYBOARD_PHRASE)
            val seen = mutableMapOf(ExerciseType.SENTENCE_ORDER to 10L, ExerciseType.SENTENCE_STEPS to 20L,
                ExerciseType.SENTENCE_WRITING to 30L)
            fun next() = choosePhraseExercise(candidates, emptyList(), { seen[it] ?: 0L })

            assertEquals(ExerciseType.KEYBOARD_PHRASE, next())
            db.recordKeyboardPhraseAnswer(phraseId, used = 1, total = 2, correct = true)
            assertEquals(2, db.getKeyboardPhraseLevels()[phraseId])
            assertFalse(phraseId in db.getFullAssemblyPhraseIds())
            seen[ExerciseType.KEYBOARD_PHRASE] = 50L
            seen[ExerciseType.SENTENCE_ORDER] = 40L
            seen[ExerciseType.SENTENCE_STEPS] = 45L
            assertEquals(ExerciseType.SENTENCE_WRITING, next())
        } finally {
            sql.endTransaction()
            db.close()
        }
    }

    @Test fun learnedWordsUnlockFullAssemblyWithoutConfirmingIt() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val set = db.createSet("Automatic full assembly", "")
            val words = listOf("甲乙", "丙丁", "戊己", "庚辛", "壬癸")
            val ids = words.map { db.addCard(set, it, "test", "test", "") }
            val source = words.joinToString("")
            val phraseId = db.savePhrase(DictionaryPhrase(setId = set, textKey = "automatic", number = 1,
                content = source, pinyin = "", translation = "", construction = ""), ids)
            val phrase = db.getPhrases(set).single()
            val vocabulary = PhraseVocabulary(words)
            val states = db.getScheduledCardsByIds(ids)
            db.saveScheduledCards(states.dropLast(1).map { it.copy(status = CardStatus.MASTERED) })
            assertEquals(0, db.sentenceOrderLevelFor(phrase, vocabulary, words))

            db.saveScheduledCards(listOf(states.last().copy(status = CardStatus.MASTERED)))
            val level = db.sentenceOrderLevelFor(phrase, vocabulary, words)
            val task = makeSentenceOrderTask(words, words.first(), level, emptyList(), source)
            assertTrue(task.isFullAssembly)
            assertEquals(2, db.getSentenceOrderLevels()[phraseId])
            assertFalse(phraseId in db.getFullAssemblyPhraseIds())
            assertEquals(0, db.getSentenceOrderStreaks()[phraseId])
            assertFalse(phraseId in db.getLearnedPhraseIds(listOf(phraseId)))
            db.recordSentenceOrderAnswer(phraseId, true, task.isFullAssembly, words.size, level)
            assertTrue(phraseId in db.getLearnedPhraseIds(listOf(phraseId)))

            db.recordSentenceOrderAnswer(phraseId, false, true, words.size, level)
            db.recordSentenceOrderAnswer(phraseId, true, false, words.size, 0)
            assertEquals(1, db.sentenceOrderLevelFor(phrase, vocabulary, words))
            assertFalse(phraseId in db.getFullAssemblyPhraseIds())
        } finally { sql.endTransaction(); db.close() }
    }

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
