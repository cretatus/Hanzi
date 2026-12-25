package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class DeferredDrillStorageInstrumentedTest {
    @Test fun backupRestoresQueueUsingRestoredCardIds() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "deferred-backup-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        val db = HanziDatabase(context)
        try {
            val set = db.createSet("Deferred backup", "")
            val first = db.addCard(set, "测猫", "cè māo", "кот", "")
            val second = db.addCard(set, "测狗", "cè gǒu", "собака", "")
            val a = DeferredDrillItem(first, ExerciseType.HANZI_TO_TRANSLATION)
            val b = DeferredDrillItem(second, ExerciseType.WRITE_HANZI)
            db.saveDeferredDrillQueue(DeferredDrillQueue().recordFailure(a).recordFailure(b).beginSeries(emptyList())
                .finishSeriesAnswer(first, a.exerciseType, false).recordOrdinaryMatchingFailure(second))
            val archive = ByteArrayOutputStream()
            writeProgressArchive(archive, db.exportProgressSnapshot())
            db.importProgressSnapshot(readProgressBackup(ByteArrayInputStream(archive.toByteArray())))
            val restoredSet = db.getSets().single { it.name == "Deferred backup" }.id
            val cards = db.getCards(restoredSet).associateBy { it.hanzi }
            val queue = db.loadDeferredDrillQueue()
            assertEquals(listOf(DeferredDrillItem(cards.getValue("测猫").id, a.exerciseType)), queue.pending)
            assertEquals(listOf(DeferredDrillItem(cards.getValue("测狗").id, b.exerciseType)), queue.active)
            assertEquals(listOf(cards.getValue("测狗").id), queue.seriesIds)
            assertEquals(listOf(OrdinaryMatchingRetry(cards.getValue("测狗").id)), queue.ordinary)
        } finally { db.close(); directory.deleteRecursively() }
    }

    @Test fun queueAndUnfinishedSeriesSurviveDatabaseReopenAndRollback() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "deferred-drill-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) }
        var db = HanziDatabase(context)
        try {
            val first = DeferredDrillItem(1, ExerciseType.HANZI_TO_TRANSLATION)
            val writing = DeferredDrillItem(2, ExerciseType.WRITE_HANZI)
            val queue = DeferredDrillQueue().recordFailure(first).recordFailure(writing).beginSeries(listOf(3))
                .finishSeriesAnswer(first.cardId, first.exerciseType, false).recordOrdinaryMatchingFailure(4)
                .recordCorrection(5,ExerciseType.WORD_MATCH).recordCorrection(6,ExerciseType.WORD_PINYIN_MATCH)
                .correctionAnswered(5,true,true)
            db.saveDeferredDrillQueue(queue)
            val board=WordMatchingBoard(listOf(1L,2L),listOf(2L,1L)).answer(1,1)
            val session=TrainingSession(ExerciseType.WORD_MATCH,listOf(3L,4L),7,board,
                PhraseMatchingQueue(listOf(1L,2L),requiredIds=listOf(1L,2L)))
            db.saveTrainingSession(session)
            db.close()
            db = HanziDatabase(context)
            assertEquals(queue, db.loadDeferredDrillQueue())
            assertEquals(session,db.getTrainingSession())
            assertEquals(listOf(6L),db.loadDeferredDrillQueue().finishCorrection(5).corrections.map { it.cardId })
            val sql = db.writableDatabase
            sql.beginTransaction()
            try {
                db.saveDeferredDrillQueue(queue.finishSeriesAnswer(writing.cardId, writing.exerciseType, true))
            } finally { sql.endTransaction() }
            db.close()
            db = HanziDatabase(context)
            assertEquals(queue, db.loadDeferredDrillQueue())
        } finally {
            db.close()
            directory.deleteRecursively()
        }
    }
}
