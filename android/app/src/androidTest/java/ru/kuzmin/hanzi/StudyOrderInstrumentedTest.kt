package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class StudyOrderInstrumentedTest {
    private fun fixture(block:(HanziDatabase,ContextWrapper)->Unit) {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"study-order-${System.nanoTime()}").apply { mkdirs() }
        val context=object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) }
        val db=HanziDatabase(context)
        try { block(db,context) } finally { db.close();dir.deleteRecursively() }
    }
    private fun only(db:HanziDatabase,ids:List<Long>) {
        val entries=db.getStudyOrder().associateBy { it.setId }
        db.saveStudyOrder(ids.map { entries.getValue(it).copy(enabled=true) }+
            entries.values.filter { it.setId !in ids }.map { it.copy(enabled=false) })
    }
    private fun word(db:HanziDatabase,set:Long,index:Int)=db.addCard(set,(0x9F80+index).toChar().toString().repeat(3),"test$index","слово$index","")

    @Test fun matchingReserveUsesDictionaryReviewOrderWithoutNewOrFutureCards()=fixture { db,_ ->
        val early=db.createSet("Early matching","")
        val late=db.createSet("Late matching","")
        only(db,listOf(early,late))
        val ids=(0..4).map { word(db,if(it<2) early else late,it) }
        val now=System.currentTimeMillis()
        db.saveScheduledCards(listOf(
            ScheduledCard(ids[0],CardStatus.REVIEW_WAITING,nextReviewAt=now-1,repeatLevel=4,enqueuedAt=30),
            ScheduledCard(ids[1],CardStatus.NEW),
            ScheduledCard(ids[2],CardStatus.REVIEW_WAITING,nextReviewAt=now-1,repeatLevel=1,enqueuedAt=1),
            ScheduledCard(ids[3],CardStatus.LEARNING,learningOrigin=LearningOrigin.REVIEW,reviewIntervalMillis=1000),
            ScheduledCard(ids[4],CardStatus.REVIEW_WAITING,nextReviewAt=now+1000)))
        assertEquals(listOf(ids[3],ids[0],ids[2]),db.matchingReviewCards(listOf(ids[3]),now).map { it.id })
        val before=db.getScheduledCardsByIds(ids)
        db.matchingReviewCards(listOf(ids[3]),now)
        assertEquals(before,db.getScheduledCardsByIds(ids))
    }

    @Test fun changingOrderKeepsActiveSessionAndAppendsNewDictionaries()=fixture { db,_ ->
        val first=db.createSet("Order A","")
        val second=db.createSet("Order B","")
        val card=word(db,first,80)
        val session=TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,listOf(card),2,activeCardIds=listOf(card))
        db.saveTrainingSession(session)
        val order=db.getStudyOrder().toMutableList()
        val i=order.indexOfFirst { it.setId==second }
        order.add(i-1,order.removeAt(i))
        db.saveStudyOrder(order)
        assertEquals(session,db.getTrainingSession())
        assertEquals(listOf(second,first),db.getStudyOrder().takeLast(2).map { it.setId })
        val third=db.createSet("Order C","")
        assertEquals(listOf(second,first,third),db.getStudyOrder().takeLast(3).map { it.setId })
    }

    @Test fun defaultsAppendResetAndMigrationDoNotGrantImplicitHskKnowledge()=fixture { db,context ->
        assertEquals((1..6).map { "HSK-$it" },db.getStudyOrder().map { it.name })
        assertTrue(db.getStudyOrder().all { it.enabled })
        db.saveTrainingSettings(TrainingSettings(6,20))
        assertEquals(1,db.getTrainingSettings()!!.firstLearningHskLevel)
        assertTrue(db.getKnownPhraseCards(7,emptySet()).isEmpty())
        val first=db.createSet("First custom","")
        val second=db.createSet("Second custom","")
        assertEquals(listOf(first,second),db.getStudyOrder().takeLast(2).map { it.setId })
        only(db,listOf(second,first))
        val savedOrder=db.getStudyOrder()
        db.resetTrainingProgress()
        assertEquals(savedOrder,db.getStudyOrder())
        db.saveTrainingSettings(TrainingSettings(6,20))
        db.writableDatabase.execSQL("DROP TABLE study_order")
        db.writableDatabase.version=56
        db.close()
        val upgraded=HanziDatabase(context)
        try {
            assertEquals(58,upgraded.readableDatabase.version)
            assertEquals(8,upgraded.getStudyOrder().size)
            assertTrue(upgraded.getStudyOrder().all { it.enabled })
            assertTrue(upgraded.getKnownPhraseCards(7,emptySet()).isEmpty())
            assertEquals(6,upgraded.getTrainingSettings()!!.knownHskLevel) // Old backup field is preserved, ignored.
        } finally { upgraded.close() }
    }

    @Test fun orderGatesNewWordsButKeepsEnabledReviewsAndSharedCards()=fixture { db,_ ->
        val first=db.createSet("First","");val second=db.createSet("Second","");val off=db.createSet("Disabled","")
        val a=word(db,first,1);val b=word(db,second,2);val shared=word(db,off,3);val hidden=word(db,off,4)
        db.linkExistingCard(second,shared)
        val now=System.currentTimeMillis()
        val due=ScheduledCard(a,CardStatus.REVIEW_WAITING,successfulReviewCycles=1,repeatLevel=2,nextReviewAt=now-1000)
        val hiddenState=ScheduledCard(hidden,CardStatus.LEARNING,cycleCorrect=4,totalPresentations=4)
        db.saveScheduledCards(listOf(due,hiddenState))
        only(db,listOf(second,first))
        assertEquals(setOf(b,shared),db.getNewCardIdsForCurrentHskLevel(7))
        assertEquals(setOf(a,b,shared),db.getAvailableTrainingCardIds(7))
        assertEquals(setOf(a,b,shared),db.getScheduledTrainingCards(7).map { it.cardId }.toSet())
        assertEquals(setOf(a,b,shared),db.getTrainingCards(7).map { it.id }.toSet())
        assertEquals(hiddenState,db.getScheduledCardsByIds(listOf(hidden)).single())
        val local=db.getLocalScheduledTrainingCards(off).map { it.cardId }.toSet()
        assertTrue(hidden in local) // Explicit local sessions ignore the general curriculum.
        db.saveScheduledCards(listOf(b,shared).map { ScheduledCard(it,CardStatus.REVIEW_WAITING,successfulReviewCycles=1,
            repeatLevel=1,nextReviewAt=now+10000) })
        assertTrue(db.getNewCardIdsForCurrentHskLevel(1).isEmpty()) // Every enabled dictionary passed once.
        val new=word(db,first,5)
        assertEquals(setOf(a,new),db.getNewCardIdsForCurrentHskLevel(1))
        only(db,listOf(first))
        assertFalse(shared in db.getAvailableTrainingCardIds(1))
        assertFalse(shared in db.getVoluntaryReviewCardIds())
        assertTrue(shared in db.getVoluntaryReviewCardIds(off))
        only(db,listOf(off))
        assertTrue(shared in db.getAvailableTrainingCardIds(1)) // One enabled membership is sufficient.
    }

    @Test fun graduatingLastCardRefillsFromNextDictionaryWithoutBorrowingDisabledWords()=fixture { db,_ ->
        val first=db.createSet("Stage A","");val next=db.createSet("Stage B","");val off=db.createSet("Stage C","")
        val a=word(db,first,10);val b=word(db,next,11);val c=word(db,off,12)
        only(db,listOf(first,next))
        val before=ScheduledCard(a,CardStatus.LEARNING,cycleCorrect=4,cycleErrors=1,totalPresentations=4,learningOrigin=LearningOrigin.NEW)
        db.saveScheduledCards(listOf(before))
        val now=System.currentTimeMillis();val config=SchedulerConfig(workingStackSize=5)
        val after=CardScheduler(config).answer(before,true,now)
        assertEquals(0,after.successfulReviewCycles) // A cycle with an error still counts as having learned the word once.
        db.saveScheduledCards(listOf(after))
        val added=db.replenishLearningStackAfterAnswer(mapOf(a to before),mapOf(a to after),config,1,null,null,now)
        assertEquals(listOf(b),added.map { it.cardId })
        assertEquals(CardStatus.LEARNING,added.single().status)
        assertEquals(CardStatus.NEW,db.getScheduledCardsByIds(listOf(c)).single().status)
        assertEquals(setOf(b),db.getNewCardIdsForCurrentHskLevel(1))
    }

    @Test fun backupRemapsDictionaryIdsAndOlderBackupGetsDefaultOrder()=fixture { db,_ ->
        val a=db.createSet("Backup A","");val b=db.createSet("Backup B","")
        val card=word(db,a,20)
        db.saveScheduledCards(listOf(ScheduledCard(card,CardStatus.LEARNING,cycleCorrect=3,totalPresentations=3)))
        only(db,listOf(b,a))
        val expected=db.getStudyOrder().map { it.name to it.enabled }
        val snapshot=db.exportProgressSnapshot()
        assertEquals(28,JSONObject(snapshot).getInt("version"))
        db.importProgressSnapshot(snapshot)
        assertEquals(expected,db.getStudyOrder().map { it.name to it.enabled })
        val restoredSet=db.getSets().single { it.name=="Backup A" }
        val restored=db.getCards(restoredSet.id).single()
        assertEquals(3,db.getScheduledCardsByIds(listOf(restored.id)).single().cycleCorrect)
        val old=JSONObject(snapshot).put("version",25)
        old.getJSONObject("tables").remove("study_order")
        db.importProgressSnapshot(old.toString())
        assertEquals((1..6).map { "HSK-$it" }+listOf("Backup A","Backup B"),db.getStudyOrder().map { it.name })
        assertTrue(db.getStudyOrder().all { it.enabled })
        assertTrue(db.getStudyOrder().none { it.name=="Extra" || it.name=="Общий китайский" })
    }

    @Test fun reviewsFollowDictionaryOrderAndRefillWorksWithoutNewWords()=fixture { db,_ ->
        val dictionaries=listOf("Review A","Review B","Review C").map { db.createSet(it,"") }
        val off=db.createSet("Review disabled","")
        val groups=dictionaries.mapIndexed { group,set -> (0..2).map { word(db,set,30+group*3+it) } }
        db.linkExistingCard(dictionaries[1],groups[0][2])
        val future=word(db,dictionaries[0],40)
        val disabled=word(db,off,41)
        only(db,dictionaries)
        val now=System.currentTimeMillis()
        val active=ScheduledCard(groups[2][2],CardStatus.LEARNING,cycleCorrect=4,totalPresentations=4,
            learningOrigin=LearningOrigin.REVIEW,repeatLevel=3)
        val waiting=groups.flatMapIndexed { group,ids -> ids.mapIndexed { index,id ->
            ScheduledCard(id,CardStatus.REVIEW_WAITING,repeatLevel=listOf(5,1,3)[group],nextReviewAt=now-1000,
                enqueuedAt=if(group==0) ((index+1)%3).toLong() else index-100L)
        } }.filter { it.cardId!=active.cardId }+
            ScheduledCard(future,CardStatus.REVIEW_WAITING,repeatLevel=1,nextReviewAt=now+100000)+
            ScheduledCard(disabled,CardStatus.REVIEW_WAITING,repeatLevel=1,nextReviewAt=now-1000)
        db.saveScheduledCards(waiting+active)
        val ranks=db.curriculumReviewRanks(now)
        assertEquals(0,ranks[groups[0][2]]) // Shared word belongs to the earliest enabled dictionary.
        assertFalse(future in ranks);assertFalse(disabled in ranks)
        val config=SchedulerConfig(workingStackSize=2,studyShare=0.0)
        val scheduler=CardScheduler(config)
        val initial=scheduler.buildWorkingStack(db.getScheduledTrainingCards(1),now,reviewCardPriority=ranks)
        assertEquals(listOf(active.cardId,groups[0][2]),initial.map { it.cardId })

        val remaining=waiting.filter { it.cardId in ranks }.toMutableList()
        val sequence=mutableListOf<Long>()
        val one=CardScheduler(config.copy(workingStackSize=1))
        while(remaining.isNotEmpty()) {
            val next=one.buildWorkingStack(remaining,now,reviewCardPriority=ranks).single().cardId
            sequence+=next;remaining.removeAll { it.cardId==next }
        }
        assertEquals(listOf(groups[0][2],groups[0][0],groups[0][1])+groups[1]+groups[2].take(2),sequence)

        val learned=scheduler.answer(active,true,now)
        db.saveScheduledCards(listOf(learned))
        assertTrue(db.getScheduledTrainingCards(1).none { it.status==CardStatus.NEW })
        val added=db.replenishLearningStackAfterAnswer(mapOf(active.cardId to active),mapOf(active.cardId to learned),
            config,1,null,null,now)
        assertEquals(listOf(groups[0][2],groups[0][0]),added.map { it.cardId })
        only(db,dictionaries.reversed())
        val reordered=CardScheduler(config.copy(workingStackSize=3)).buildWorkingStack(db.getScheduledTrainingCards(1),now,
            reviewCardPriority=db.curriculumReviewRanks(now))
        assertTrue(reordered.map { it.cardId }.containsAll(added.map { it.cardId }))
        assertEquals(groups[2][0],reordered.last().cardId)
    }
}
