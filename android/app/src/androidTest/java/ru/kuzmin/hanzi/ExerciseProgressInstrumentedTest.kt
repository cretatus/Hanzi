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
