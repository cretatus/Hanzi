package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseDuplicatesInstrumentedTest {
    private fun payload() = JSONObject("""{"version":1,"phrases":[{
        "content":"我喝茶。","translation":"Я пью чай.",
        "words":[{"hanzi":"我","pinyin":"wǒ","translation":"я"},
        {"hanzi":"喝","pinyin":"hē","translation":"пить"},
        {"hanzi":"茶","pinyin":"chá","translation":"чай"}]}]}""")

    @Test fun previewRejectsFormattingDuplicatesButKeepsFirstPhraseAndShowsReason() {
        val root = payload()
        root.getJSONArray("phrases").put(JSONObject(root.getJSONArray("phrases").getJSONObject(0).toString())
            .put("content", "“我 喝茶！”"))
        val catalog = listOf(HanziCard(1, "我", "wǒ", "я"), HanziCard(2, "喝", "hē", "пить"), HanziCard(3, "茶", "chá", "чай"))
        val result = parsePhraseImport(root.toString(), 1, catalog)
        assertEquals(2, result.sourceCount)
        assertEquals(1, result.phrases.size)
        assertTrue(result.issues.single().contains("повтор фразы"))
    }

    @Test fun textAndPreparedImportsMatchAcrossFormattingWithoutResettingOrCrossingDictionaries() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val firstSet = db.createSet("Duplicate import A ${System.nanoTime()}", "")
        val otherSet = db.createSet("Duplicate import B ${System.nanoTime()}", "")
        try {
            val catalog = db.getTextImportCards()
            val cards = listOf("我", "喝", "茶").map { text -> catalog.first { it.hanzi == text && it.isSystem } }
            val ids = cards.map { it.id }
            assertEquals(1, db.importRecognizedText(firstSet, ids, listOf(
                ImportedTextPhrase("“我喝茶。", "wǒ hē chá", ids),
                ImportedTextPhrase("我 喝茶！", "wǒ hē chá", ids),
            )))
            val original = db.getPhrases(firstSet).single()
            repeat(2) { db.recordPhraseAnswer(original.id, true); db.recordSentenceOrderAnswer(original.id, true) }
            val wordProgress = db.getScheduledCardsByIds(ids)
            assertEquals(0, db.importRecognizedText(firstSet, ids, listOf(ImportedTextPhrase("我喝茶？", "", ids))))
            assertEquals(original.id, db.getPhrases(firstSet).single().id)
            val batch = parsePhraseImport(payload().toString(), firstSet, catalog)
            assertTrue(batch.issues.isEmpty())
            assertEquals(PhraseImportResult(0, 1), db.importPreparedPhrases(firstSet, batch.phrases, "ru"))
            val updated = db.getPhrases(firstSet).single()
            assertEquals(original.id, updated.id)
            assertEquals("Я пью чай.", updated.translation)
            assertEquals(listOf("我", "喝", "茶"), updated.exerciseData.getValue(ExerciseType.SENTENCE_ORDER).orderingTokens)
            assertEquals(2, db.getPhraseLearningStreaks()[original.id])
            assertEquals(2, db.getSentenceOrderStreaks()[original.id])
            assertTrue(original.id in db.getFullAssemblyPhraseIds())
            assertEquals(wordProgress, db.getScheduledCardsByIds(ids))
            assertEquals(0, db.importRecognizedText(firstSet, ids, listOf(ImportedTextPhrase("『我喝茶。』", "", ids))))
            assertEquals(updated, db.getPhrases(firstSet).single())
            val elsewhere = parsePhraseImport(payload().toString(), otherSet, catalog)
            assertEquals(PhraseImportResult(1, 0), db.importPreparedPhrases(otherSet, elsewhere.phrases, "ru"))
            assertNotEquals(original.id, db.getPhrases(otherSet).single().id)
            assertEquals(1, db.getPhrases(firstSet).size)
        } finally {
            db.deleteSet(firstSet)
            db.deleteSet(otherSet)
            db.close()
        }
    }
}
