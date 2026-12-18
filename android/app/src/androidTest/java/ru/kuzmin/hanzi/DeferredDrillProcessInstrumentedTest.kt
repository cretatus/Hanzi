package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

/** Run seed, force-stop the isolated .uitest application, then run verify. */
class DeferredDrillProcessInstrumentedTest {
    @Test fun seed() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val set = db.createSet("Deferred process restart", "")
            val first = db.addCard(set, "测猫", "cè māo", "кот", "")
            val second = db.addCard(set, "测狗", "cè gǒu", "собака", "")
            val a = DeferredDrillItem(first, ExerciseType.HANZI_TO_TRANSLATION)
            val b = DeferredDrillItem(second, ExerciseType.WRITE_HANZI)
            db.saveDeferredDrillQueue(DeferredDrillQueue().recordFailure(a).recordFailure(b).beginSeries(emptyList())
                .finishSeriesAnswer(first, a.exerciseType, false))
        } finally { db.close() }
    }

    @Test fun verify() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val set = db.getSets().single { it.name == "Deferred process restart" }.id
            val cards = db.getCards(set).associateBy { it.hanzi }
            val first = cards.getValue("测猫").id
            val second = cards.getValue("测狗").id
            val queue = db.loadDeferredDrillQueue()
            assertEquals(listOf(DeferredDrillItem(first, ExerciseType.HANZI_TO_TRANSLATION)), queue.pending)
            assertEquals(listOf(DeferredDrillItem(second, ExerciseType.WRITE_HANZI)), queue.active)
            assertEquals(listOf(second), queue.seriesIds)
        } finally { db.close() }
    }
}
