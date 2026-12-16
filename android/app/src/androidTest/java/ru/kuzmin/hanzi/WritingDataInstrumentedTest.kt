package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.ScheduledCard

/** Guards the offline writing dataset against accidental loss of HSK coverage. */
class WritingDataInstrumentedTest {
    @Test
    fun easierWritingTaskPreservesWordStreakAndHasOneStrokeMinimum() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = database.writableDatabase
        sql.beginTransaction()
        sql.delete("writing_progress", "hanzi=?", arrayOf("三"))
        val setId = database.createSet("Writing difficulty ${System.nanoTime()}", "")
        try {
            val cardId = database.addCard(setId, "三", "sān", "три", "")
            val schedule = ScheduledCard(cardId, CardStatus.LEARNING, cycleCorrect = 2, globalCorrectStreak = 7)
            database.saveScheduledCards(listOf(schedule))
            database.recordAnswer(cardId, true)
            val before = database.getCards(setId).single()
            database.recordWritingResult(cardId, "三", 3, true)
            database.recordWritingResult(cardId, "三", 3, true)
            assertEquals(3, database.getWritingProgress(cardId, "三").requiredTailStrokes)
            // This is the difficulty-only update applied after completed guided tracing.
            database.recordWritingResult(cardId, "三", 3, false)
            assertEquals(2, database.getWritingProgress(cardId, "三").requiredTailStrokes)
            assertEquals(schedule, database.getScheduledCards(setId).single())
            assertEquals(before, database.getCards(setId).single())
            repeat(3) { database.recordWritingResult(cardId, "三", 3, false) }
            assertEquals(1, database.getWritingProgress(cardId, "三").requiredTailStrokes)
            database.recordWritingResult(cardId, "三", 3, true)
            assertEquals(2, database.getWritingProgress(cardId, "三").requiredTailStrokes)
        } finally {
            sql.endTransaction()
            database.close()
        }
    }

    @Test
    fun writingDataCoversEveryHskOneToSixCharacter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val hsk = JSONObject(context.assets.open("hsk_writing_strokes.json").bufferedReader().use { it.readText() })
        val available = hsk.getJSONArray("characters").let { array ->
            buildSet {
                repeat(array.length()) { add(array.getJSONObject(it).getString("hanzi")) }
            }
        }
        val allSets = JSONObject(context.assets.open("system_catalog.json").bufferedReader().use { it.readText() }).getJSONArray("sets")
        val seed = org.json.JSONArray((0 until allSets.length()).map { allSets.getJSONObject(it) }.filter { it.getString("name").startsWith("HSK-") })
        val expected = buildSet {
            repeat(seed.length()) { setIndex ->
                val cards = seed.getJSONObject(setIndex).getJSONArray("cards")
                repeat(cards.length()) { cardIndex ->
                    cards.getJSONObject(cardIndex).getString("hanzi").forEach { character ->
                        if (character in '\u3400'..'\u9fff') add(character.toString())
                    }
                }
            }
        }
        assertEquals(expected, available)
    }
}
