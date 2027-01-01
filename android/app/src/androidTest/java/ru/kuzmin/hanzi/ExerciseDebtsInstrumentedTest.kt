package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.data.checkpointCardFailure
import ru.kuzmin.hanzi.data.recoverPendingCardFailure
import ru.kuzmin.hanzi.training.CardAnswerMode
import ru.kuzmin.hanzi.training.SchedulerConfig
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.MutableTrainingClock
import ru.kuzmin.hanzi.training.ScheduledCard

class ExerciseDebtsInstrumentedTest {
    @Test fun activeDebtQueueSurvivesReopeningAndProgressImport() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir,"exercise-debts-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory,name)
        }
        val clock = MutableTrainingClock(1000)
        var db = HanziDatabase(context,clock)
        try {
            val id = db.addCard(db.createSet("Debt fixture",""),"测试债务","cèshì zhàiwù","тест долгов","")
            val debts = listOf(ExerciseType.HANZI_TO_TONES,ExerciseType.SENTENCE_ORDER)
            db.saveScheduledCards(listOf(ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=6,
                totalPresentations=8,totalCorrect=6,totalErrors=2,cycleErrors=2,exerciseDebts=debts)))
            db.close()
            db = HanziDatabase(context,clock)
            assertEquals(debts,db.getScheduledCardsByIds(listOf(id)).single().exerciseDebts)
            db.importProgressSnapshot(db.exportProgressSnapshot())
            val restored = db.findCardsByHanzi("测试债务").single().id
            val state = db.getScheduledCardsByIds(listOf(restored)).single()
            assertEquals(debts,state.exerciseDebts)
            assertEquals(6,state.cycleCorrect)
            assertEquals(CardStatus.LEARNING,state.status)
            assertEquals(0L,state.nextReviewAt)
            // A displayed error must survive even without pressing Next.
            val card = db.getCardsByIds(listOf(restored)).single()
            val question = TrainingQuestion(card,ExerciseType.HANZI_TO_TRANSLATION,card.hanzi,
                card.translation,listOf(card.translation,"ошибка"))
            db.checkpointCardFailure(question,"ошибка",1,CardAnswerMode.ORDINARY,SchedulerConfig(),clock.nowMillis())
            db.close()
            db = HanziDatabase(context,clock)
            val failed = db.recoverPendingCardFailure().single()
            assertEquals(debts+ExerciseType.HANZI_TO_TRANSLATION,failed.exerciseDebts)
            assertEquals(0,failed.cycleCorrect)
            assertTrue(db.recoverPendingCardFailure().isEmpty())
            val debtPauseMillis = 10 * 60_000L
            clock.advanceBy(debtPauseMillis - 1)
            db.checkpointCardFailure(question,card.translation,1,CardAnswerMode.ORDINARY,SchedulerConfig(),clock.nowMillis())
            val early = db.recoverPendingCardFailure().single()
            assertEquals("Debt remains 1 ms before the pause ends", failed.exerciseDebts, early.exerciseDebts)
            assertEquals(1,early.cycleCorrect)
            assertTrue(db.recoverPendingCardFailure().isEmpty())

            clock.advanceBy(1)
            db.checkpointCardFailure(question,card.translation,1,CardAnswerMode.ORDINARY,SchedulerConfig(),clock.nowMillis())
            db.close()
            db = HanziDatabase(context,clock)
            val repaired = db.recoverPendingCardFailure().single()
            assertEquals("Only the answered debt closes at the end of the pause", debts, repaired.exerciseDebts)
            assertEquals(2,repaired.cycleCorrect)
            assertTrue(db.recoverPendingCardFailure().isEmpty())
        } finally {
            db.close()
            directory.deleteRecursively()
        }
    }
}
