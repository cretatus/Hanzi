package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class StudyShareInstrumentedTest {
    private fun fixture(block:(HanziDatabase)->Unit) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(context.cacheDir,"study-share-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(context) { override fun getDatabasePath(name:String)=File(dir,name) })
        try { block(db) } finally { db.close();dir.deleteRecursively() }
    }
    @Test fun fractionalSettingAndActualStackSurviveBackupAndSettingChangeReplansOnlySession()=fixture { db ->
        val set=db.createSet("Share backup","")
        val ids=(0..1).map { db.addCard(set,"份".repeat(it+2),"fen","часть$it","") }
        val words=ids.map { ScheduledCard(it,CardStatus.LEARNING,cycleCorrect=4,totalPresentations=4) }
        db.saveScheduledCards(words)
        for(share in listOf(0.0,0.15,0.35,1.0)) {
            db.saveTrainingSettings(TrainingSettings(0,5,studyShare=share))
            assertEquals(share,db.getTrainingSettings()!!.studyShare,0.00001)
        }
        db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,ids.take(1),0,activeCardIds=ids))
        assertEquals(ids,db.getTrainingSession()!!.activeCardIds)
        val snapshot=db.exportProgressSnapshot()
        db.saveTrainingSettings(TrainingSettings(0,5,studyShare=0.25))
        assertNull(db.getTrainingSession())
        assertEquals(words,db.getScheduledCardsByIds(ids))
        db.importProgressSnapshot(snapshot)
        assertEquals(1.0,db.getTrainingSettings()!!.studyShare,0.00001)
        val restoredSet=db.getSets().single { it.name=="Share backup" }
        val restoredIds=db.getCards(restoredSet.id).sortedBy { it.hanzi.length }.map { it.id }
        assertEquals(restoredIds,db.getTrainingSession()!!.activeCardIds)
        assertEquals(restoredIds.take(1),db.getTrainingSession()!!.roundCardIds)
        assertTrue(db.getScheduledCardsByIds(restoredIds).all { it.cycleCorrect==4 })
    }

    @Test fun unfinishedLaterDictionaryBacklogDoesNotBypassShareOrReviewOrderOnRefill()=fixture { db ->
        val sets=listOf("Early reviews","Later unfinished","New words").map { db.createSet(it,"") }
        val ids=sets.mapIndexed { group,set -> (0 until if(group==1) 25 else 6).map { index ->
            db.addCard(set,(0x9E00+group*40+index).toChar().toString().repeat(3),"test$group$index","слово$group$index","")
        } }
        val order=db.getStudyOrder()
        db.saveStudyOrder(sets.map { id -> order.single { it.setId==id } }+order.filter { it.setId !in sets }.map { it.copy(enabled=false) })
        val now=System.currentTimeMillis()
        db.saveScheduledCards(ids[0].mapIndexed { i,id -> ScheduledCard(id,
            if(i<2) CardStatus.LEARNING else CardStatus.REVIEW_WAITING,repeatLevel=2,cycleCorrect=if(i<2) 4 else 0,
            learningOrigin=if(i<2) LearningOrigin.REVIEW else LearningOrigin.NONE,nextReviewAt=now-1,successfulReviewCycles=1) }+
            ids[1].map { ScheduledCard(it,CardStatus.LEARNING,repeatLevel=1,cycleCorrect=4,
                learningOrigin=LearningOrigin.REVIEW,successfulReviewCycles=1) })
        val stored=db.getScheduledTrainingCards(1)
        val ranks=db.curriculumReviewRanks(now)
        val config=SchedulerConfig(workingStackSize=5,studyShare=0.4)
        val stack=CardScheduler(config).buildWorkingStack(stored,now,reviewCardPriority=ranks,currentActiveIds=emptySet())
        assertEquals(2,stack.count { it.learningOrigin==LearningOrigin.NEW })
        assertTrue(stack.filter { it.learningOrigin==LearningOrigin.REVIEW }.all { it.cardId in ids[0] })
        db.saveScheduledCards(stack)
        val before=stack.first { it.learningOrigin==LearningOrigin.REVIEW }.copy(cycleCorrect=4)
        db.saveScheduledCards(listOf(before))
        db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,stack.map { it.cardId },0,activeCardIds=stack.map { it.cardId }))
        val after=CardScheduler(config).answer(before,true,now)
        db.saveScheduledCards(listOf(after))
        val added=db.replenishLearningStackAfterAnswer(mapOf(before.cardId to before),mapOf(after.cardId to after),config,1,null,null,now)
        assertEquals(1,added.size)
        assertTrue(added.single().cardId in ids[0])
        assertEquals(LearningOrigin.REVIEW,added.single().learningOrigin)
        assertEquals(25,db.getScheduledCardsByIds(ids[1]).count { it.cycleCorrect==4 })
    }
}
