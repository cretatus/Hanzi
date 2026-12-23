package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class CompletedConsolidationInstrumentedTest {
    private val day=86_400_000L

    @Test fun upgradeAndBackupRecoverCompletedCyclesWithoutExtraAnswersOrRepeatedGraduation() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"completed-consolidation-${System.nanoTime()}").apply { mkdirs() }
        val context=object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) }
        val clock=MutableTrainingClock(Instant.parse("2026-12-19T10:00:00Z").toEpochMilli())
        var db=HanziDatabase(context,clock)
        try {
            db.saveTrainingSettings(TrainingSettings(0,20))
            val set=db.createSet("Legacy consolidation","")
            var ids=listOf("甲甲","乙乙","丙丙").map { db.addCard(set,it,"test","слово","") }
            val completedAt=clock.nowMillis()-day
            ids.forEach { id ->
                db.recordAnswer(id,true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
                db.writableDatabase.execSQL("UPDATE training_answers SET answered_at=? WHERE card_id=?",arrayOf(completedAt,id))
            }
            val states=ids.mapIndexed { i,id -> ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=listOf(5,7,4)[i],
                cleanCycles=3,consolidationStep=2,learningOrigin=LearningOrigin.REVIEW,repeatLevel=3,
                reviewIntervalMillis=4*day,nextReviewAt=clock.nowMillis()-1000,globalCorrectStreak=25,
                totalCorrect=25,totalPresentations=26,totalErrors=1,successfulReviewCycles=3) }
            db.saveScheduledCards(states)
            val reviewsBefore=db.readableDatabase.rawQuery("SELECT COUNT(*) FROM successful_review_events WHERE card_id IN (${ids.joinToString(",")})",null).use { it.moveToFirst();it.getLong(0) }
            val backup=db.exportProgressSnapshot()
            db.writableDatabase.version=55
            db.close()
            db=HanziDatabase(context,clock)
            assertEquals(58,db.readableDatabase.version)
            fun assertRecovered() {
                val saved=db.getScheduledCardsByIds(ids).associateBy { it.cardId }
                ids.take(2).forEach { id ->
                    val card=saved.getValue(id)
                    assertEquals(CardStatus.REVIEW_WAITING,card.status)
                    assertEquals(4*day,card.reviewIntervalMillis)
                    assertEquals(completedAt+4*day,card.nextReviewAt)
                    assertEquals(completedAt,card.enqueuedAt)
                    assertEquals(0,card.cycleCorrect);assertEquals(0,card.consolidationStep)
                    assertEquals(4,card.cleanCycles);assertEquals(4,card.successfulReviewCycles)
                    assertEquals(25,card.totalCorrect);assertEquals(26,card.totalPresentations)
                    assertEquals(25,card.globalCorrectStreak);assertEquals(1,card.totalErrors)
                }
                assertEquals(states.last().copy(cardId=ids.last()),saved.getValue(ids.last()))
                assertEquals(listOf(ids.last()),CardScheduler().buildWorkingStack(saved.values.toList(),clock.nowMillis()).map { it.cardId })
                assertEquals(3L,db.readableDatabase.rawQuery("SELECT COUNT(*) FROM training_answers WHERE card_id IN (${ids.joinToString(",")})",null).use { it.moveToFirst();it.getLong(0) })
                assertEquals(reviewsBefore+2,db.readableDatabase.rawQuery("SELECT COUNT(*) FROM successful_review_events WHERE card_id IN (${ids.joinToString(",")})",null).use { it.moveToFirst();it.getLong(0) })
            }
            assertRecovered()
            normalizeCompletedConsolidationStorage(db.writableDatabase,clock.nowMillis())
            assertRecovered()
            db.importProgressSnapshot(backup)
            val restoredSet=db.getSets().single { it.name=="Legacy consolidation" }
            val restoredCards=db.getCards(restoredSet.id).associateBy { it.hanzi }
            ids=listOf("甲甲","乙乙","丙丙").map { restoredCards.getValue(it).id }
            assertRecovered()
        } finally { db.close();dir.deleteRecursively() }
    }

    @Test fun configuredThresholdAndExpiredRecoveredTimerUseOrdinaryReviewCredit() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"completed-threshold-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) },
            MutableTrainingClock(Instant.parse("2026-12-19T10:00:00Z").toEpochMilli()))
        try {
            val now=Instant.parse("2026-12-19T10:00:00Z").toEpochMilli()
            db.saveTrainingSettings(TrainingSettings(0,20,wordCorrectAnswersRequired=7))
            val set=db.createSet("Threshold","")
            val ids=listOf("丁丁","戊戊").map { db.addCard(set,it,"test","слово","") }
            db.saveScheduledCards(ids.mapIndexed { i,id -> ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=6+i,
                cleanCycles=3,consolidationStep=1,repeatLevel=3,reviewIntervalMillis=4*day) })
            db.recordAnswer(ids.last(),true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            db.writableDatabase.execSQL("UPDATE training_answers SET answered_at=? WHERE card_id=?",arrayOf(now-10*day,ids.last()))
            normalizeCompletedConsolidationStorage(db.writableDatabase,now)
            val saved=db.getScheduledCardsByIds(ids).associateBy { it.cardId }
            assertEquals(6,saved.getValue(ids.first()).cycleCorrect)
            assertEquals(CardStatus.LEARNING,saved.getValue(ids.first()).status)
            val expired=saved.getValue(ids.last())
            assertEquals(CardStatus.REVIEW_WAITING,expired.status)
            assertEquals(now-6*day,expired.nextReviewAt)
            val active=CardScheduler(SchedulerConfig(correctAnswersPerCycle=7,reviewStartingCorrectAnswers=3))
                .buildWorkingStack(listOf(expired),now).single()
            assertEquals(CardStatus.LEARNING,active.status)
            assertEquals(3,active.cycleCorrect)
        } finally { db.close();dir.deleteRecursively() }
    }
}
