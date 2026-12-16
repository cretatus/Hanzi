package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.TrainingSettings
import ru.kuzmin.hanzi.training.CardScheduler
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.SchedulerConfig

class ReviewSettingsInstrumentedTest {
    @Test fun settingsAreClampedMigratedAndRestoredWithoutResettingActiveCycles() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        try {
            val defaults = TrainingSettings(0, 20)
            database.saveTrainingSettings(defaults)
            assertEquals(3, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            database.saveTrainingSettings(defaults.copy(reviewStartingCorrectAnswers = 99))
            assertEquals(4, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            database.saveTrainingSettings(defaults.copy(reviewStartingCorrectAnswers = -1))
            assertEquals(0, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            database.saveTrainingSettings(defaults.copy(wordCorrectAnswersRequired = 1, reviewStartingCorrectAnswers = 3))
            assertEquals(0, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)

            database.saveTrainingSettings(defaults.copy(reviewStartingCorrectAnswers = 2))
            val snapshot = database.exportProgressSnapshot()
            database.saveTrainingSettings(defaults.copy(reviewStartingCorrectAnswers = 0))
            database.importProgressSnapshot(snapshot)
            assertEquals(2, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            val oldSnapshot = JSONObject(snapshot).put("version", 12)
            val row = oldSnapshot.getJSONObject("tables").getJSONArray("training_settings").getJSONObject(0)
            row.remove("review_starting_correct_answers")
            database.importProgressSnapshot(oldSnapshot.toString())
            assertEquals(3, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            row.put("word_correct_answers_required", 2)
            database.importProgressSnapshot(oldSnapshot.toString())
            assertEquals(1, database.getTrainingSettings()!!.reviewStartingCorrectAnswers)
            val stored = database.readableDatabase.rawQuery("SELECT review_starting_correct_answers FROM training_settings", null)
                .use { it.moveToFirst(); it.getInt(0) }
            assertEquals(1, stored)

            val hsk = database.getSets().first { it.name == "HSK-1" }
            val phrases = database.getPhrases(hsk.id)
            val card = database.getScheduledCards(hsk.id).first().copy(
                status = CardStatus.REVIEW_WAITING, repeatLevel = 1, nextReviewAt = 0,
            )
            val scheduler = CardScheduler(SchedulerConfig(reviewStartingCorrectAnswers = 3))
            val active = scheduler.buildWorkingStack(listOf(card), 0).single()
            database.saveScheduledCards(listOf(active))
            database.onUpgrade(database.writableDatabase, 41, 42)
            assertEquals(phrases, database.getPhrases(hsk.id))
            assertEquals(active, database.getScheduledCardsByIds(listOf(active.cardId)).single())
            val failed = scheduler.answer(active, false, 0)
            database.saveScheduledCards(listOf(failed))
            assertEquals(0, scheduler.beginCycle(database.getScheduledCardsByIds(listOf(active.cardId)).single()).cycleCorrect)
        } finally {
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }
}
