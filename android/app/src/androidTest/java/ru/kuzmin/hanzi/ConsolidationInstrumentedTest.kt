package ru.kuzmin.hanzi

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ConsolidationInstrumentedTest {
    private fun fixture(block: (HanziDatabase,MutableTrainingClock,ContextWrapper)->Unit) {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=File(target.cacheDir,"consolidation-${System.nanoTime()}").apply { mkdirs() }
        val context=object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(directory,name) }
        val clock=MutableTrainingClock(Instant.parse("2026-12-16T09:00:00Z").toEpochMilli())
        val db=HanziDatabase(context,clock)
        try { block(db,clock,context) } finally { db.close();directory.deleteRecursively() }
    }

    @Test fun sequentialWrongChoiceDecrementsBothWordsAndHalvesBothIntervals() = fixture { db,clock,_ ->
        val set = db.createSet("Sequential answers", "")
        val first = db.addCard(set,"看","kàn","смотреть","")
        val second = db.addCard(set,"听","tīng","слушать","")
        val hour = 3_600_000L
        db.saveScheduledCards(listOf(
            ScheduledCard(first,CardStatus.LEARNING,cycleCorrect=3,reviewIntervalMillis=8*hour),
            ScheduledCard(second,CardStatus.LEARNING,cycleCorrect=2,reviewIntervalMillis=4*hour)))
        val result = db.recordWordMatchingPair(first,second,CardScheduler(),clock.nowMillis(),allowLearned=true,
            exerciseType=ExerciseType.SENTENCE_STEPS).associateBy { it.cardId }
        assertEquals(2,result.getValue(first).cycleCorrect)
        assertEquals(1,result.getValue(second).cycleCorrect)
        assertEquals(4*hour,result.getValue(first).reviewIntervalMillis)
        assertEquals(2*hour,result.getValue(second).reviewIntervalMillis)
    }

    @Test fun mainUserPhraseSettingAndOutsideHskException() = fixture { db,_,_ ->
        val userSet = db.createSet("User phrases", "")
        val commonSet = db.createSet("General Chinese fixture", "")
        val hsk = db.getSets().first { it.name == "HSK-1" && it.isReadOnly }
        val hskCard = db.getCards(hsk.id).first()
        db.linkExistingCard(userSet, hskCard.id)
        val outside = db.addCard(userSet, "龘", "da", "дракон", "")
        db.linkExistingCard(commonSet, outside)
        db.writableDatabase.execSQL("UPDATE card_sets SET is_read_only=1 WHERE id=?", arrayOf(commonSet))
        assertTrue(outside in db.getUserCardsOutsideHsk())
        assertTrue(db.isUserCardOutsideHsk(outside))
        assertFalse(hskCard.id in db.getUserCardsOutsideHsk())
        assertFalse(db.isUserCardOutsideHsk(hskCard.id))
        db.saveScheduledCards(listOf(ScheduledCard(hskCard.id, CardStatus.LEARNING, totalPresentations=1),
            ScheduledCard(outside, CardStatus.LEARNING, totalPresentations=1)))
        val phrase=db.savePhrase(DictionaryPhrase(setId=userSet,textKey="shared",number=1,
            content=hskCard.hanzi+"龘",pinyin="",translation="общее слово",construction="",
            exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)),listOf(hskCard.id,outside))
        db.configureConsolidation(null,1,false,false)
        assertFalse(db.consolidationPlan(hskCard.id).availablePhrases.any { it.id==phrase })
        assertTrue(db.consolidationPlan(outside).availablePhrases.any { it.id==phrase })
        assertFalse(db.masteryPhraseDetails(hskCard.id).any { it.phrase.id==phrase })
        assertTrue(db.masteryPhraseDetails(outside).any { it.phrase.id==phrase })
        db.configureConsolidation(null,1,false,true)
        assertTrue(db.consolidationPlan(hskCard.id).availablePhrases.any { it.id==phrase })
        assertTrue(db.masteryPhraseDetails(hskCard.id).any { it.phrase.id==phrase })
        assertFalse(TrainingSettings(0,20).includeUserPhrasesInMainTraining)
        val settings=TrainingSettings(0,20,includeUserPhrasesInMainTraining=true)
        db.saveTrainingSettings(settings)
        val backup=db.exportProgressSnapshot()
        db.saveTrainingSettings(settings.copy(includeUserPhrasesInMainTraining=false))
        db.importProgressSnapshot(backup)
        assertTrue(db.getTrainingSettings()!!.includeUserPhrasesInMainTraining)
    }

    @Test fun masteryDetailsMigrationKeepsExistingProgressAndMarksUnknownResults() = fixture { db,_,_ ->
        SQLiteDatabase.create(null).use { sql ->
            sql.execSQL("CREATE TABLE phrase_order_progress(phrase_id INTEGER PRIMARY KEY,correct_streak INTEGER NOT NULL,full_assembly_last_success_at INTEGER NOT NULL)")
            sql.execSQL("CREATE TABLE card_progress(card_id INTEGER PRIMARY KEY,correct_answers INTEGER NOT NULL)")
            sql.execSQL("INSERT INTO phrase_order_progress VALUES(3,2,100)")
            sql.execSQL("INSERT INTO card_progress VALUES(5,42)")
            db.onUpgrade(sql,57,58)
            sql.rawQuery("SELECT correct_streak,last_assembly_result FROM phrase_order_progress",null).use {
                assertTrue(it.moveToFirst()); assertEquals(2,it.getInt(0)); assertEquals(-1,it.getInt(1))
            }
            sql.rawQuery("SELECT correct_answers,last_writing_result,last_writing_at FROM card_progress",null).use {
                assertTrue(it.moveToFirst()); assertEquals(42,it.getInt(0)); assertEquals(-1,it.getInt(1)); assertEquals(0L,it.getLong(2))
            }
        }
    }

    @Test fun masteryDetailsKeepLastResultsAndAvailablePhrasesAcrossBackup() = fixture { db,_,context ->
        val set = db.createSet("Mastery details", "")
        val other = db.createSet("Other phrases", "")
        val card = db.addCard(set, "木木", "mumu", "дерево", "")
        db.saveScheduledCards(listOf(ScheduledCard(card, CardStatus.LEARNING, totalPresentations=1)))
        val knownWords = listOf("很好", "很多", "很大").map { db.addCard(other, it, "test", "test", "") }
        db.saveScheduledCards(knownWords.map { ScheduledCard(it, CardStatus.LEARNING, totalPresentations=1) })
        db.configureConsolidation(null,1,false,true)
        fun add(owner: Long, number: Int, content: String) = db.savePhrase(DictionaryPhrase(
            setId=owner,textKey="details",number=number,content=content,pinyin="",translation="Перевод $number",construction="",
            exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)),listOf(card))
        val first=add(set,1,"木木很好。")
        val second=add(other,2,"木木很多。")
        val third=add(other,3,"木木很大。")
        db.recordAnswer(card,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
        db.recordAnswer(card,false,exerciseType=ExerciseType.HANZI_TO_PINYIN.name)
        val mastery=db.cardMastery(card)
        assertEquals(true,mastery.exerciseResults[ExerciseType.HANZI_TO_TRANSLATION])
        assertEquals(false,mastery.exerciseResults[ExerciseType.HANZI_TO_PINYIN])
        assertNull(mastery.exerciseResults[ExerciseType.PINYIN_TO_HANZI])
        assertTrue(mastery.strokeTotal>0)
        val strokes=loadWritingCharacters(context).single { it.hanzi=="木" }.strokes.size
        db.recordAnswer(card,true,exerciseType=ExerciseType.WRITE_HANZI.name)
        assertNull(db.cardMastery(card).exerciseResults[ExerciseType.WRITE_HANZI]) // Older history may omit hinted drawings.
        db.recordWritingResult(card,"木",strokes,false)
        assertEquals(false,db.cardMastery(card).exerciseResults[ExerciseType.WRITE_HANZI])
        assertEquals(true,db.cardMastery(card,preview=MasteryPreview(ExerciseType.WRITE_HANZI,true,writingHanzi="木")).exerciseResults[ExerciseType.WRITE_HANZI])
        db.recordSentenceOrderAnswer(first,true,fullAssembly=true)
        db.recordSentenceOrderAnswer(first,false,fullAssembly=true)
        db.recordSentenceOrderAnswer(second,true,fullAssembly=true)
        db.recordSentenceOrderAnswer(third,false,fullAssembly=false)
        val details=db.masteryPhraseDetails(card).associateBy { it.phrase.id }
        assertEquals(3,details.size)
        assertEquals(false,details.getValue(first).lastCorrect)
        assertFalse(details.getValue(first).completed)
        assertEquals(true,details.getValue(second).lastCorrect)
        assertTrue(details.getValue(second).completed)
        assertEquals("Other phrases",details.getValue(second).dictionaryName)
        assertEquals(false,details.getValue(third).lastCorrect)
        val preview=db.masteryPhraseDetails(card,MasteryPreview(ExerciseType.SENTENCE_ORDER,true,first,true)).associateBy { it.phrase.id }
        assertEquals(true,preview.getValue(first).lastCorrect)
        assertTrue(preview.getValue(first).completed)
        assertFalse(db.masteryPhraseDetails(card).first { it.phrase.id==first }.completed)
        val snapshot=JSONObject(db.exportProgressSnapshot())
        db.importProgressSnapshot(snapshot.toString())
        val restored=db.getCards(db.getSets().single { it.name=="Mastery details" }.id).single().id
        assertEquals(false,db.cardMastery(restored).exerciseResults[ExerciseType.WRITE_HANZI])
        val restoredDetails=db.masteryPhraseDetails(restored).associateBy { it.phrase.content }
        assertEquals(false,restoredDetails.getValue("木木很好。").lastCorrect)
        assertEquals(true,restoredDetails.getValue("木木很多。").lastCorrect)
        assertEquals(false,restoredDetails.getValue("木木很大。").lastCorrect)
        val old=JSONObject(snapshot.toString()).put("version",26)
        val rows=old.getJSONObject("tables").getJSONArray("phrase_order_progress")
        for(i in 0 until rows.length()) rows.getJSONObject(i).remove("last_assembly_result")
        val oldCardProgress=old.getJSONObject("tables").getJSONArray("card_progress")
        for(i in 0 until oldCardProgress.length()) {
            oldCardProgress.getJSONObject(i).remove("last_writing_result")
            oldCardProgress.getJSONObject(i).remove("last_writing_at")
        }
        db.importProgressSnapshot(old.toString())
        val legacyCard=db.getCards(db.getSets().single { it.name=="Mastery details" }.id).single().id
        assertNull(db.cardMastery(legacyCard).exerciseResults[ExerciseType.WRITE_HANZI])
        val legacy=db.masteryPhraseDetails(legacyCard).associateBy { it.phrase.content }
        assertEquals(false,legacy.getValue("木木很好。").lastCorrect)
        assertEquals(true,legacy.getValue("木木很多。").lastCorrect)
        assertNull(legacy.getValue("木木很大。").lastCorrect)
    }

    @Test fun masteryCountsExerciseTypesAndStrokesWhileTrackingPhrasesSeparately() = fixture { db,_,context ->
        val set = db.createSet("Mastery fixture", "")
        val other = db.createSet("Other mastery phrases", "")
        val card = db.addCard(set, "木木", "mùmù", "дерево", "")
        db.saveScheduledCards(listOf(ScheduledCard(card,CardStatus.LEARNING,totalPresentations=1)))
        val knownWord = db.addCard(other, "很好", "henhao", "хорошо", "")
        db.saveScheduledCards(listOf(ScheduledCard(knownWord,CardStatus.LEARNING,totalPresentations=1)))
        db.configureConsolidation(set,7,false)
        fun phrase(owner: Long, number: Int) = db.savePhrase(DictionaryPhrase(setId=owner, textKey="mastery", number=number,
            content="木木很好。", pinyin="", translation="Очень хорошо", construction="",
            exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)), listOf(card))
        val first = phrase(set, 1)
        phrase(other, 2)
        val initial = db.cardMastery(card)
        assertEquals(setOf(first),initial.unfinishedPhraseIds)
        db.recordAnswer(card, true, exerciseType=ExerciseType.HANZI_TO_TONES.name)
        assertEquals(initial.earned + 1, db.cardMastery(card).earned)
        repeat(2) { db.recordAnswer(card, false, exerciseType=ExerciseType.HANZI_TO_TONES.name) }
        assertEquals(initial.earned, db.cardMastery(card).earned)
        db.recordSentenceOrderAnswer(first, true, fullAssembly=false)
        assertEquals(initial.earned, db.cardMastery(card).earned)
        db.recordSentenceOrderAnswer(first, true, fullAssembly=true)
        assertEquals(initial.earned + 1, db.cardMastery(card).earned)
        assertTrue(db.cardMastery(card).unfinishedPhraseIds.isEmpty())
        val strokes=loadWritingCharacters(context).single { it.hanzi=="木" }.strokes.size
        repeat(strokes) { db.recordWritingResult("木", strokes, true) }
        db.recordWritingResult("木", strokes, false)
        assertEquals(strokes - 1, db.getWritingProgress("木").masteryStrokes)
        val snapshot = db.exportProgressSnapshot()
        val before = db.cardMastery(card)
        db.importProgressSnapshot(snapshot)
        val restored = db.getCards(db.getSets().single { it.name == "Mastery fixture" }.id).single().id
        db.configureConsolidation(db.getSets().single { it.name == "Mastery fixture" }.id,7,false)
        assertEquals(before.copy(unfinishedPhraseIds=emptySet()), db.cardMastery(restored).copy(unfinishedPhraseIds=emptySet()))
        assertEquals(strokes - 1, db.getWritingProgress("木").masteryStrokes)
    }

    @Test fun masteryAndDetailsUseSameBuildablePhraseSetAsPhraseTraining() = fixture { db,_,_ ->
        val set = db.createSet("Available phrases", "")
        val other = db.createSet("Other vocabulary", "")
        val target = db.addCard(set, "龘", "da", "дракон", "")
        val known = db.addCard(other, "靐", "bing", "гром", "")
        val unknown = db.addCard(other, "齉", "nang", "носовой", "")
        db.saveScheduledCards(listOf(
            ScheduledCard(target, CardStatus.LEARNING, totalPresentations = 1),
            ScheduledCard(known, CardStatus.LEARNING, totalPresentations = 1)))
        db.configureConsolidation(set, 1, false)
        fun phrase(owner: Long, number: Int, text: String, cards: List<Long>) =
            db.savePhrase(DictionaryPhrase(setId = owner, textKey = "eligibility", number = number,
                content = text, pinyin = "", translation = "перевод", construction = "",
                exerciseTypes = emptySet()), cards)
        val available = phrase(set, 1, "龘靐。", listOf(target, known))
        val locked = phrase(set, 2, "龘齉。", listOf(target, unknown))
        phrase(set, 3, "龘靐！", listOf(target, known)) // Same sentence, different punctuation.
        phrase(set, 4, "龘。", listOf(target)) // One word cannot be assembled.
        phrase(other, 5, "龘靐靐。", listOf(target, known)) // Another user dictionary.
        assertEquals(setOf(available), db.consolidationPlan(target).availablePhrases.map { it.id }.toSet())
        assertEquals(setOf(available), db.masteryPhraseDetails(target).map { it.phrase.id }.toSet())
        assertEquals(setOf(available), db.cardMastery(target).unfinishedPhraseIds)

        db.saveScheduledCards(listOf(ScheduledCard(unknown, CardStatus.LEARNING, totalPresentations = 1)))
        assertEquals(setOf(available, locked), db.masteryPhraseDetails(target).map { it.phrase.id }.toSet())
        assertEquals(setOf(available, locked), db.cardMastery(target).unfinishedPhraseIds)
        db.recordSentenceOrderAnswer(available, true, fullAssembly = true)
        assertEquals(setOf(locked), db.cardMastery(target).unfinishedPhraseIds)
        assertTrue(db.masteryPhraseDetails(target).single { it.phrase.id == available }.completed)
    }

    @Test fun incidentalMatchingGraduatesWithoutHoldingTheIntervalForMastery() = fixture { db,clock,_ ->
        val set=db.createSet("Targeted consolidation","")
        val id=db.addCard(set,"龘龘","dada","дракон","")
        db.configureConsolidation(set,1,true)
        val types=setOf(ExerciseType.HANZI_TO_TRANSLATION,ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH)
        db.setMasteryTypes(id,types)
        db.recordAnswer(id,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
        val initial=db.cachedCardMastery(id)
        assertEquals(1,initial.earned);assertEquals(3,initial.total)
        db.recordAnswer(id,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
        assertEquals(initial,db.cachedCardMastery(id))
        val state=ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=4,repeatLevel=3,cleanCycles=3,
            consolidationStep=2,reviewIntervalMillis=4000,totalPresentations=1)
        db.saveScheduledCards(listOf(state))
        val scheduler=CardScheduler(SchedulerConfig(initialIntervalMillis=1000,minIntervalMillis=1000))
        val incidental=db.recordWordMatchingPair(id,id,scheduler,clock.nowMillis()).single()
        assertEquals(0,incidental.consolidationStep)
        assertEquals(CardStatus.REVIEW_WAITING,incidental.status)
        assertEquals(8000L,incidental.reviewIntervalMillis)
        assertEquals(5,matchingCycleCorrectCounts(listOf(incidental),5,clock.nowMillis()).getValue(id))
        assertFalse(db.cachedCardMastery(id).complete)
        db.saveScheduledCards(listOf(state))
        val done=db.recordWordMatchingPair(id,id,scheduler,clock.nowMillis(),exerciseType=ExerciseType.WORD_PINYIN_MATCH).single()
        assertEquals(0,done.consolidationStep)
        assertEquals(CardStatus.REVIEW_WAITING,done.status)
        assertEquals(8000L,done.reviewIntervalMillis)
        assertTrue(db.cachedCardMastery(id).complete)
    }

    @Test fun masteryCacheDoesNotRetainRolledBackAnswers() = fixture { db,_,_ ->
        val set = db.createSet("Mastery rollback fixture", "")
        val card = db.addCard(set, "木木", "mùmù", "дерево", "")
        val before = db.cachedCardMastery(card)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            db.recordAnswer(card, true, exerciseType = ExerciseType.HANZI_TO_TONES.name)
            assertEquals(before.earned + 1, db.cachedCardMastery(card).earned)
        } finally { sql.endTransaction() }
        assertEquals(before, db.cachedCardMastery(card))
    }

    @Test fun annualMigrationAndOldBackupPreserveHistoryAndReplaceInfinity() = fixture { db,clock,context ->
        val set=db.createSet("Annual review","")
        val first=db.addCard(set,"年年","niannian","каждый год","")
        val second=db.addCard(set,"年后","nianhou","после года","")
        db.saveScheduledCards(listOf(ScheduledCard(first,CardStatus.LEARNING,totalPresentations=8,totalCorrect=8,
            cleanCycles=4,globalCorrectStreak=8),ScheduledCard(second,CardStatus.LEARNING)))
        db.recordAnswer(first,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
        val now=clock.nowMillis();val year=ANNUAL_REVIEW_INTERVAL_MILLIS
        db.writableDatabase.execSQL("UPDATE card_scheduler SET status='MASTERED',next_review_at=0 WHERE card_id=?",arrayOf(first))
        db.writableDatabase.execSQL("UPDATE card_scheduler SET status='REVIEW_WAITING',review_interval_millis=?,next_review_at=? WHERE card_id=?",
            arrayOf(2*year,now+2*year,second))
        db.writableDatabase.version=54
        db.close()
        val upgraded=HanziDatabase(context,clock)
        try {
            assertEquals(61,upgraded.readableDatabase.version)
            val saved=upgraded.getScheduledCardsByIds(listOf(first)).single()
            assertEquals(CardStatus.REVIEW_WAITING,saved.status)
            assertEquals(year,saved.reviewIntervalMillis);assertEquals(now+year,saved.nextReviewAt)
            assertEquals(8,saved.totalCorrect);assertEquals(8,saved.globalCorrectStreak)
            assertEquals(4,saved.cleanCycles)
            assertEquals(now+year,upgraded.getScheduledCardsByIds(listOf(second)).single().nextReviewAt)
            val snapshot=JSONObject(upgraded.exportProgressSnapshot())
            val rows=snapshot.getJSONObject("tables").getJSONArray("card_scheduler")
            for(i in 0 until rows.length()) if(rows.getJSONObject(i).getLong("card_id")==first) {
                rows.getJSONObject(i).put("status","MASTERED").put("next_review_at",0)
            }
            upgraded.importProgressSnapshot(snapshot.toString())
            val restored=upgraded.getCards(upgraded.getSets().single { it.name=="Annual review" }.id).single { it.hanzi=="年年" }
            val after=upgraded.getScheduledCardsByIds(listOf(restored.id)).single()
            assertEquals(saved.copy(cardId=restored.id),after)
            assertEquals(1,upgraded.getCardLearningDetails(restored.id).exerciseStats.single().correct)
            assertTrue(after.isAvailableForVoluntaryReview(now))
            assertFalse(after.isAvailableForVoluntaryReview(now+year))
        } finally { upgraded.close() }
    }

    @Test fun restoreReplacesAllAiPromptTemplatesWithoutKeyConflicts() = fixture { db,_,_ ->
        val saved = AiPromptTemplates(explain="explain", check="check", error="error", memory="memory")
        db.saveAiPromptTemplates(saved)
        val snapshot = db.exportProgressSnapshot()
        db.saveAiPromptTemplates(AiPromptTemplates(explain="changed", check="changed", error="changed", memory="changed"))
        db.importProgressSnapshot(snapshot)
        assertEquals(saved, db.getAiPromptTemplates())
    }

    @Test fun errorsReturnGreenCardsToTodaysReviewFactAndPersistAcrossBackup() = fixture { db,clock,_ ->
        val set = db.createSet("Review returns", "")
        val a = db.addCard(set,"甲甲","jia","first","")
        val b = db.addCard(set,"乙乙","yi","second","")
        val c = db.addCard(set,"丙丙","bing","third","")
        val now = clock.nowMillis()
        val day = StatisticsPeriods(now)
        val tomorrow = day.today.plusDays(1).atStartOfDay(day.zone).toInstant().toEpochMilli()
        val scheduler = CardScheduler()
        fun green(id: Long, due: Long) = ScheduledCard(id,CardStatus.REVIEW_WAITING,
            nextReviewAt=due,reviewIntervalMillis=86_400_000)
        db.saveScheduledCards(listOf(green(a,now+1000),green(b,tomorrow+1000),green(c,tomorrow+2000)))
        val initial = db.getDashboardStats()
        assertEquals(1,initial.todayTimersRemaining)
        db.recordWordMatchingPair(a,b,scheduler,now,allowLearned=true,exerciseType=ExerciseType.SENTENCE_STEPS)
        val returned = db.getDashboardStats()
        assertEquals(initial.todayTimersExpired+2,returned.todayTimersExpired)
        assertEquals(0,returned.todayTimersRemaining)
        assertEquals(initial.monthTimersExpired+2,returned.monthTimersExpired)
        assertEquals(setOf(a,b),db.getDailyWordProgress(now).expired)
        // Simulate records created before explicit loss markers existed.
        db.writableDatabase.execSQL("DELETE FROM card_timer_history WHERE started_at=0 AND due_at=?",arrayOf(now))
        assertEquals(returned.todayTimersExpired,db.getDashboardStats().todayTimersExpired)
        assertEquals(returned.monthTimersExpired,db.getDashboardStats().monthTimersExpired)
        assertEquals(setOf(a,b),db.getDailyWordProgress(now).expired)
        // A second error while already yellow and a manual deferral do not add losses.
        val yellow = db.getScheduledCardsByIds(listOf(a)).single()
        db.saveScheduledCards(listOf(scheduler.answer(yellow,false,now),green(c,tomorrow+3000)))
        // Even a nearby incorrect answer is not evidence of a loss if a timer was rescheduled.
        db.recordAnswer(c,false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
        assertEquals(setOf(a,b),db.getDailyWordProgress(now).expired)
        clock.advanceBy(2000)
        assertEquals(returned.todayTimersExpired,db.getDashboardStats().todayTimersExpired)
        db.importProgressSnapshot(db.exportProgressSnapshot())
        assertEquals(2,db.getDailyWordProgress(clock.nowMillis()).expired.size)
        assertEquals(returned.todayTimersExpired,db.getDashboardStats().todayTimersExpired)
    }

    @Test fun expiredTimersSurviveRelearningAndEarlyRewindsAreNotExpirations() = fixture { db,clock,_ ->
        val set=db.createSet("Timers fixture","")
        val a=db.addCard(set,"甲甲","jia","первое","")
        val b=db.addCard(set,"乙乙","yi","второе","")
        val scheduler=CardScheduler(SchedulerConfig(initialIntervalMillis=1000,minIntervalMillis=1000))
        val active=ScheduledCard(a,CardStatus.LEARNING,cycleCorrect=4,totalPresentations=4)
        db.saveScheduledCards(listOf(active))
        db.saveScheduledCards(listOf(scheduler.answer(active,true,clock.nowMillis())))
        assertEquals(1,db.getDashboardStats().todayTimersStarted)
        assertEquals(0,db.getDashboardStats().todayTimersExpired)
        clock.advanceBy(1500)
        assertEquals(1,db.getDashboardStats().todayTimersExpired)
        var state=scheduler.beginCycle(db.getScheduledCardsByIds(listOf(a)).single())
        db.saveScheduledCards(listOf(state))
        repeat(2) { state=scheduler.answer(state,true,clock.nowMillis());db.saveScheduledCards(listOf(state)) }
        assertEquals(CardStatus.REVIEW_WAITING,state.status)
        assertEquals(1,db.getDashboardStats().todayTimersStarted)
        assertEquals(1,db.getDashboardStats().todayTimersExpired)
        var waiting=ScheduledCard(b,CardStatus.REVIEW_WAITING,nextReviewAt=clock.nowMillis()+1000,reviewIntervalMillis=1000)
        db.saveScheduledCards(listOf(waiting))
        clock.advanceBy(500)
        waiting=waiting.copy(nextReviewAt=clock.nowMillis()+10_000)
        db.saveScheduledCards(listOf(waiting))
        clock.advanceBy(700)
        assertEquals(1,db.getDashboardStats().todayTimersExpired)
        val stats=db.getDashboardStats()
        val snapshot=db.exportProgressSnapshot()
        assertEquals(30,JSONObject(snapshot).getInt("version"))
        assertTrue(snapshot.length<200_000)
        db.importProgressSnapshot(snapshot)
        assertEquals(stats,db.getDashboardStats())
        // A small legacy full-state fixture also seeds its currently armed timers.
        db.importProgressSnapshot(JSONObject(snapshot).put("version",1).toString())
        assertEquals(0,db.getDashboardStats().todayTimersExpired)
        clock.advanceBy(3000)
        assertEquals(1,db.getDashboardStats().todayTimersExpired)
        val owner=db.getSets().single { it.name=="Timers fixture" }.id
        db.deleteCard(owner,db.getCards(owner).single { it.hanzi=="甲甲" }.id)
        assertEquals(0,db.getDashboardStats().todayTimersExpired)
    }

    @Test fun fullWritingNeedsAnActualUnassistedAttemptAndOnlyAvailableOwnPhrasesHoldPractice() = fixture { db,clock,_ ->
        val set=db.createSet("Practice fixture","")
        val other=db.createSet("Other phrases","")
        val a=db.addCard(set,"木木","mumu","дерево","")
        val b=db.addCard(set,"龘龘","dada","дракон","")
        db.configureConsolidation(set,1,true)
        db.saveScheduledCards(listOf(ScheduledCard(a,CardStatus.LEARNING,cleanCycles=3,consolidationStep=2,totalPresentations=1),ScheduledCard(b)))
        val strokes=loadWritingCharacters(InstrumentationRegistry.getInstrumentation().targetContext).single { it.hanzi=="木" }.strokes.size
        repeat(strokes-1) { db.recordWritingResult("木",strokes,true) }
        assertEquals(strokes,db.getWritingProgress("木").requiredTailStrokes)
        assertFalse(db.getWritingProgress("木").fullDrawingCorrect)
        assertFalse(db.prepareConsolidation(db.getScheduledCardsByIds(listOf(a)).single()).writingComplete)
        db.recordWritingResult("木",strokes,true)
        assertTrue(db.getWritingProgress("木").fullDrawingCorrect)
        assertTrue(db.prepareConsolidation(db.getScheduledCardsByIds(listOf(a)).single()).writingComplete)
        val cached=db.consolidationPlan(a)
        db.saveScheduledCards(listOf(db.getScheduledCardsByIds(listOf(a)).single().copy(cycleCorrect=1,totalPresentations=2)))
        assertSame(cached,db.consolidationPlan(a)) // Ordinary credits must not rebuild the plan or vocabulary.
        fun phrase(owner:Long,text:String,ids:List<Long>)=db.savePhrase(DictionaryPhrase(setId=owner,textKey="test",number=1,
            content=text,pinyin="",translation="",construction="",exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)),ids)
        val own=phrase(set,"木木龘龘。",listOf(a,b))
        phrase(other,"木木木木。",listOf(a))
        assertTrue(db.consolidationPlan(a).phrases.isEmpty()) // The second word is still new.
        db.saveScheduledCards(listOf(ScheduledCard(b,CardStatus.LEARNING,totalPresentations=1)))
        assertEquals(listOf(own),db.consolidationPlan(a).phrases.map { it.id })
        db.recordSentenceOrderAnswer(own,true,true,2,0)
        assertTrue(db.consolidationPlan(a).pending) // Other words must also be learned.
        db.saveScheduledCards(listOf(ScheduledCard(b,CardStatus.REVIEW_WAITING,nextReviewAt=clock.nowMillis()+1000,totalPresentations=1)))
        assertFalse(db.consolidationPlan(a).pending)
        clock.advanceBy(1000)
        assertTrue(db.consolidationPlan(a).pending) // Expiry invalidates the plan without an answer.
        db.recordWritingResult("木",strokes,false)
        assertFalse(db.getWritingProgress("木").fullDrawingCorrect)
    }

    @Test fun migrationAndOldBackupsPreserveProgressAndRecoverTheCleanCycleStreak() = fixture { db,clock,context ->
        val set=db.createSet("Migration fixture","")
        val id=db.addCard(set,"木木","mumu","дерево","")
        db.saveScheduledCards(listOf(ScheduledCard(id,CardStatus.LEARNING,totalPresentations=10,
            successfulReviewCycles=3,cleanCycles=3,consolidationStep=2,learningOrigin=LearningOrigin.REVIEW,reviewIntervalMillis=4000)))
        val strokes=loadWritingCharacters(context).single { it.hanzi=="木" }.strokes.size
        repeat(strokes) { db.recordWritingResult("木",strokes,true) }
        val snapshot=JSONObject(db.exportProgressSnapshot())
        db.importProgressSnapshot(snapshot.toString())
        val restored=db.getCards(db.getSets().single { it.name=="Migration fixture" }.id).single().id
        assertEquals(2,db.getScheduledCardsByIds(listOf(restored)).single().consolidationStep)
        assertTrue(db.getWritingProgress("木").fullDrawingCorrect)
        val old=JSONObject(snapshot.toString()).put("version",22)
        val tables=old.getJSONObject("tables")
        tables.remove("card_timer_history")
        for(i in 0 until tables.getJSONArray("card_scheduler").length()) {
            tables.getJSONArray("card_scheduler").getJSONObject(i).remove("clean_cycles")
            tables.getJSONArray("card_scheduler").getJSONObject(i).remove("consolidation_step")
        }
        for(i in 0 until tables.getJSONArray("writing_progress").length()) {
            tables.getJSONArray("writing_progress").getJSONObject(i).remove("full_drawing_correct")
            tables.getJSONArray("writing_progress").getJSONObject(i).remove("mastery_strokes")
        }
        db.importProgressSnapshot(old.toString())
        val after=db.getScheduledCards(db.getSets().single { it.name=="Migration fixture" }.id).single()
        assertEquals(3,after.cleanCycles);assertEquals(1,after.consolidationStep)
        assertEquals(10,after.totalPresentations)
        assertEquals(strokes,db.getWritingProgress("木").requiredTailStrokes)
        assertFalse(db.getWritingProgress("木").fullDrawingCorrect)
        db.writableDatabase.execSQL("ALTER TABLE card_scheduler DROP COLUMN clean_cycles")
        db.writableDatabase.execSQL("ALTER TABLE card_scheduler DROP COLUMN consolidation_step")
        db.writableDatabase.execSQL("ALTER TABLE writing_progress DROP COLUMN full_drawing_correct")
        db.writableDatabase.execSQL("DROP TABLE card_timer_history")
        db.writableDatabase.version=51
        db.close()
        val upgraded=HanziDatabase(context,clock)
        try {
            assertEquals(61,upgraded.readableDatabase.version)
            val saved=upgraded.getScheduledCards(upgraded.getSets().single { it.name=="Migration fixture" }.id).single()
            assertEquals(after,saved)
        } finally { upgraded.close() }
    }
}
