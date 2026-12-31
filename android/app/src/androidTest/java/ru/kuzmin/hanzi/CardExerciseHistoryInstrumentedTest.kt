package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardStatus

class CardExerciseHistoryInstrumentedTest {
    @Test fun recentExercisesKeepTenEntriesAndPreserveSnapshots() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            val suffix = System.nanoTime()
            val wordSet = db.createSet("Words $suffix", "")
            val phraseSetName = "Phrases $suffix"
            val phraseSet = db.createSet(phraseSetName, "")
            val cardId = db.addCard(wordSet, "甲乙", "jiǎyǐ", "тест", "")
            val phrase = DictionaryPhrase(setId = phraseSet, textKey = "history", number = 1,
                content = "甲乙丙丁。", pinyin = "", translation = "", construction = "")
            val snapshot = db.getScheduledCardsByIds(listOf(cardId)).single().copy(
                status = CardStatus.LEARNING, cycleCorrect = 4,
                exerciseDebts = listOf(ExerciseType.HANZI_TO_TRANSLATION),
            )
            db.saveScheduledCards(listOf(snapshot))
            repeat(11) {
                db.recordAnswer(cardId, true, exerciseType = ExerciseType.HANZI_TO_PINYIN.name)
            }
            sql.execSQL("""
                INSERT INTO training_answers(card_id,set_id,is_correct,exercise_type,answered_at)
                VALUES(?,?,?,?,?)
            """.trimIndent(), arrayOf(cardId, wordSet, 1, ExerciseType.HANZI_TO_TRANSLATION.name, 1L))
            val progress = ExerciseProgressSnapshot(ExerciseProgressUnit.WORDS, 4, 4)
            val context = ExerciseHistoryContext(phrase, progress, "same-exercise")
            db.recordAnswer(cardId, false, exerciseType = ExerciseType.SENTENCE_STEPS.name,
                history = context.copy(progress = progress.copy(reached = 2)))
            db.recordAnswer(cardId, true, exerciseType = ExerciseType.SENTENCE_STEPS.name, history = context)
            db.saveScheduledCards(listOf(snapshot.copy(cycleCorrect = 1, exerciseDebts = emptyList())))

            val history = db.recentCardExercises(cardId)
            assertEquals(10, history.size)
            val exercise = history.first()
            assertEquals(ExerciseType.SENTENCE_STEPS.name, exercise.type)
            assertFalse(exercise.correct)
            assertEquals(4, exercise.cycleCorrect)
            assertEquals(1, exercise.debtCount)
            assertEquals(progress, exercise.progress)
            assertEquals(phrase.content, exercise.phrase)
            assertEquals(phraseSetName, exercise.dictionary)
            assertEquals(ExerciseType.HANZI_TO_TRANSLATION.name, history[1].type)
            assertNull(history[1].cycleCorrect)
            assertNull(history[1].debtCount)
            assertTrue(history.drop(2).all { it.type == ExerciseType.HANZI_TO_PINYIN.name })
        } finally {
            sql.endTransaction()
            db.close()
        }
    }
}
