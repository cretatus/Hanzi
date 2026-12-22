package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ExtraDictionaryInstrumentedTest {
    @Test fun globalCountersIncludeAllCardsOnceAndTrackTimersRegardlessOfStudyOrder() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"extra-totals-${System.nanoTime()}").apply { mkdirs() }
        val clock=MutableTrainingClock(1_800_000_000_000L)
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) },clock)
        try {
            val before=db.getSets().single { it.name=="Extra" }
            val total=db.readableDatabase.rawQuery("SELECT COUNT(*) FROM cards",null).use { it.moveToFirst();it.getInt(0) }
            assertTrue(before.cardCount>0);assertEquals(total,before.cardCount)
            val first=db.createSet("Extra counters A","");val second=db.createSet("Extra counters B","")
            val ids=(0..3).map { db.addCard(first,(0x9FA0+it).toChar().toString().repeat(3),"test$it","слово$it","") }
            db.linkExistingCard(second,ids[0]);db.linkExistingCard(second,ids[1])
            val now=clock.nowMillis()
            db.saveScheduledCards(listOf(
                ScheduledCard(ids[0],CardStatus.LEARNING,cycleCorrect=4,totalPresentations=4),
                ScheduledCard(ids[1],CardStatus.REVIEW_WAITING,repeatLevel=1,nextReviewAt=now+1000),
                ScheduledCard(ids[2],CardStatus.REVIEW_WAITING,repeatLevel=1,nextReviewAt=now-1000)))
            db.recordAnswer(ids[0],true,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            db.recordAnswer(ids[2],false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            val updated=db.getSets().single { it.name=="Extra" }
            assertEquals(before.cardCount+4,updated.cardCount)
            assertEquals(before.introducedCards+3,updated.introducedCards)
            assertEquals(before.learnedCards+1,updated.learnedCards)
            assertEquals(before.trainingCards+2,updated.trainingCards)
            assertEquals(before.waitingCards+1,updated.waitingCards)
            assertEquals(before.unintroducedCards+1,updated.unintroducedCards)
            assertEquals(before.correctAnswers+1,updated.correctAnswers)
            assertEquals(before.wrongAnswers+1,updated.wrongAnswers)
            db.saveStudyOrder(db.getStudyOrder().map { it.copy(enabled=false) }+StudyDictionary(before.id,"Extra",true))
            assertTrue(db.getStudyOrder().none { it.setId==before.id })
            assertEquals(updated,db.getSets().single { it.name=="Extra" })
            clock.advanceBy(2000)
            val expired=db.getSets().single { it.name=="Extra" }
            assertEquals(updated.cardCount,expired.cardCount)
            assertEquals(updated.introducedCards,expired.introducedCards)
            assertEquals(before.learnedCards,expired.learnedCards)
            assertEquals(before.trainingCards+3,expired.trainingCards)
        } finally { db.close();dir.deleteRecursively() }
    }
}
