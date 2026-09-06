package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Guards the offline writing dataset against accidental loss of HSK coverage. */
class WritingDataInstrumentedTest {
    @Test
    fun writingDataCoversEveryHskOneToSixCharacter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val hsk = JSONObject(context.assets.open("hsk_writing_strokes.json").bufferedReader().use { it.readText() })
        val available = hsk.getJSONArray("characters").let { array ->
            buildSet {
                repeat(array.length()) { add(array.getJSONObject(it).getString("hanzi")) }
            }
        }
        val seed = org.json.JSONArray(context.assets.open("hsk_seed.json").bufferedReader().use { it.readText() })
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
