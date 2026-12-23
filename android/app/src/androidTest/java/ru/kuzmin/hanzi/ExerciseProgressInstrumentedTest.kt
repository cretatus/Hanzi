package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ExerciseProgressInstrumentedTest {
    @Test fun visibleCardCsvPreservesOrderTranslationsAndLinkedPhraseCounts() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"cards-csv-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) })
        try {
            val set=db.createSet("CSV fixture","")
            val first=db.addCard(set,"你","nǐ","ты; вы","заметка")
            val second=db.addCard(set,"好","hǎo","хорошо","")
            db.saveCardTranslation(first,"en","you")
            db.savePhrase(DictionaryPhrase(setId=set,textKey="phrase",number=1,content="你好",pinyin="",
                translation="привет",construction=""),listOf(first,second))
            assertEquals(mapOf(first to 1,second to 1),db.getLinkedPhraseCounts(listOf(first,second)))
            val rows=CardListCsv.decode(db.exportCardListCsv(listOf(second,first)))
            assertEquals(listOf("好","你"),rows.map { it.hanzi })
            assertEquals("ты; вы",rows[1].translation)
            assertEquals("you",rows[1].translationEnglish)
            assertEquals("заметка",rows[1].note)
        } finally { db.close();dir.deleteRecursively() }
    }

    @Test fun dailyWordBalanceUsesLearningAndTimerHistoryAndSurvivesBackup() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "daily-words-${System.nanoTime()}").apply { mkdirs() }
        val now = StatisticsPeriods(System.currentTimeMillis()).start(1) + 12 * 60 * 60 * 1000L
        val start = StatisticsPeriods(now).start(1)
        val clock = MutableTrainingClock(now)
        val db = HanziDatabase(object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(dir, name) }, clock)
        try {
            val set = db.createSet("Daily words fixture", "")
            val ids = (0..4).map { db.addCard(set, (0x9F80 + it).toChar().toString().repeat(2), "pinyin$it", "word$it", "") }
            val sql = db.writableDatabase
            sql.execSQL("INSERT INTO learning_events(card_id,event_type,happened_at) VALUES(?,'NEW_WORD',?)", arrayOf(ids[0], start - 1000))
            sql.execSQL("INSERT INTO learning_events(card_id,event_type,happened_at) VALUES(?,'LEARNED_WORD',?)", arrayOf(ids[0], now - 1000))
            sql.execSQL("INSERT INTO learning_events(card_id,event_type,happened_at) VALUES(?,'LEARNED_WORD',?)", arrayOf(ids[1], start - 1000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,1)", arrayOf(ids[0], now + 100000, now - 1000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,1)", arrayOf(ids[1], now + 100000, now - 2000))
            sql.execSQL("INSERT INTO successful_review_events(card_id,set_id,happened_at) VALUES(?,?,?)", arrayOf(ids[1], set, now - 2000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,0)", arrayOf(ids[2], now - 1000, start - 100000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,was_learned) VALUES(?,?,?,0)", arrayOf(ids[3], start, start - 100000))
            sql.execSQL("INSERT INTO card_timer_history(card_id,due_at,started_at,cancelled_at) VALUES(?,?,?,?)", arrayOf(ids[4], now - 1000, start - 100000, now - 2000))
            val progress = db.getDailyWordProgress(now)
            assertEquals(-1, progress.balance)
            assertEquals(1, progress.newCount)
            assertEquals(setOf(ids[2], ids[3]), progress.expired)
            assertEquals(setOf(ids[0], ids[1]), db.getPreviouslyLearnedCardIds(ids))
            val backup = db.exportProgressSnapshot()
            db.importProgressSnapshot(backup)
            assertEquals(-1, db.getDailyWordProgress(now).balance)
            assertEquals(1, db.getDailyWordProgress(now).newCount)
        } finally { db.close(); dir.deleteRecursively() }
    }

    @Test fun dailyBoundaryGoalBackupAndReadOnlyDictionaryPreview() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"header-${System.nanoTime()}").apply { mkdirs() }
        val clock=MutableTrainingClock(Instant.parse("2026-12-19T10:00:00Z").toEpochMilli())
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name: String)=File(dir,name) },clock)
        try {
            val set=db.createSet("Header fixture","")
            val a=db.addCard(set,"甲甲","jia","первое","")
            val b=db.addCard(set,"乙乙","yi","второе","")
            val now=clock.nowMillis()
            db.saveScheduledCards(listOf(ScheduledCard(a,CardStatus.LEARNING,cycleCorrect=4),
                ScheduledCard(b,CardStatus.REVIEW_WAITING,nextReviewAt=now+100000)))
            assertEquals(200,db.getDailyCorrectGoal())
            db.saveTrainingSettings(TrainingSettings(0,20,dailyCorrectGoal=9999))
            db.recordAnswer(a,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            db.recordAnswer(b,false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            val yesterday=StatisticsPeriods(now).start(1)-1
            db.writableDatabase.execSQL("UPDATE training_answers SET answered_at=? WHERE is_correct=1",arrayOf(yesterday))
            assertEquals(0,db.getTodayCorrectAnswers(now))
            db.recordAnswer(a,true,exerciseType=ExerciseType.WORD_MATCH.name)
            assertEquals(1,db.getTodayCorrectAnswers(now))
            val cards=db.getCards(set)
            val q=TrainingQuestion(cards.single { it.id==a },ExerciseType.HANZI_TO_TRANSLATION,"","первое",listOf("первое"))
            val before=db.getHeaderWordCounts(set,now)
            val (old,projected)=db.headerAnswerStates(HeaderAnswer(q,q.correctAnswer),SchedulerConfig(),now)
            assertEquals(HeaderWordCounts(1,1,0,2),before)
            assertEquals(HeaderWordCounts(2,0,0,2),before.withChanges(old,projected,setOf(a,b),now))
            assertEquals(before,db.getHeaderWordCounts(set,now))
            assertEquals(4,db.getScheduledCardsByIds(listOf(a)).single().cycleCorrect)
            val queue=PhraseMatchingQueue(listOf(a,b),drillRemainingIds=listOf(a),drillTotal=4,sourceWords=setOf("甲甲"))
            assertEquals(queue,parsePhraseMatchingQueue(matchingBoardJson(null,queue)))
            assertEquals(4,queue.remap { it+100 }?.drillTotal)
            val drill=DeferredDrillQueue().beginSeries(listOf(a,b)).finishSeriesAnswer(a,ExerciseType.HANZI_TO_TRANSLATION,true)
            db.saveDeferredDrillQueue(drill)
            assertEquals(2,db.loadDeferredDrillQueue().seriesTotal)
            assertEquals(drill,parseDeferredDrillQueue(deferredDrillJson(drill)))
            val snapshot=db.exportProgressSnapshot()
            db.saveTrainingSettings(TrainingSettings(0,20,dailyCorrectGoal=0))
            assertEquals(0,db.getDailyCorrectGoal())
            db.importProgressSnapshot(snapshot)
            assertEquals(9999,db.getTrainingSettings()?.dailyCorrectGoal)
            assertEquals(2,db.loadDeferredDrillQueue().seriesTotal)
        } finally { db.close();dir.deleteRecursively() }
    }
}
