package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseImportInstrumentedTest {
    private val cards = listOf(HanziCard(1, "我", "wǒ", "я"), HanziCard(2, "喝", "hē", "пить"), HanziCard(3, "茶", "chá", "чай"))
    private fun payload() = JSONObject("""{"version":1,"phrases":[{
        "content":"我喝茶。","translation":"Я пью чай.",
        "words":[{"hanzi":"我","pinyin":"wǒ","translation":"я"},{"hanzi":"喝","pinyin":"hē","translation":"пить"},{"hanzi":"茶","pinyin":"chá","translation":"чай"}],
        "exercises":[{"type":"SENTENCE_GAP","target":{"hanzi":"茶","pinyin":"chá"},
        "question":"我喝____。","correct":"茶","options":["茶","书","车"]}]}]}""")
    private fun JSONObject.row() = getJSONArray("phrases").getJSONObject(0)

    @Test fun preparedDataEnablesOnlyValidatedExercisesForTheirTarget() {
        val preview = parsePhraseImport(payload().toString(), 7, cards)
        assertTrue(preview.issues.isEmpty())
        val phrase = preview.phrases.single()
        assertEquals(listOf(1L, 2L, 3L), phrase.linkedCardIds)
        assertEquals("wǒ hē chá", phrase.pinyin)
        assertEquals(setOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_GAP), phrase.exerciseTypes)
        assertEquals(listOf("我", "喝", "茶"), phrase.exerciseData.getValue(ExerciseType.SENTENCE_ORDER).orderingTokens)
        assertEquals(setOf("茶\u0000chá"), phrase.cardExerciseData.keys)
    }

    @Test fun invalidTaskDoesNotDiscardPhraseOrEnableItsType() {
        val root = payload()
        root.row().getJSONArray("exercises").getJSONObject(0).put("options", JSONArray(listOf("茶", "茶")))
        val preview = parsePhraseImport(root.toString(), 7, cards)
        assertEquals(1, preview.phrases.size)
        assertEquals(1, preview.issues.size)
        assertEquals(setOf(ExerciseType.SENTENCE_ORDER), preview.phrases.single().exerciseTypes)
    }

    @Test fun allSevenTypesCanBeImportedWithPreparedCardSpecificData() {
        val root = payload()
        val tasks = root.row().getJSONArray("exercises")
        fun task(type: String, question: String, correct: String, wrong: String) = JSONObject()
            .put("type", type).put("target", JSONObject().put("hanzi", "茶").put("pinyin", "chá"))
            .put("question", question).put("correct", correct).put("options", JSONArray(listOf(correct, wrong)))
        tasks.put(task("COLLOCATION", "喝____", "茶", "书"))
        tasks.put(task("CONFUSABLE_WORDS", "我喝____。", "茶", "查"))
        tasks.put(task("SENTENCE_MATCH", "我喝…", "茶。", "书。"))
        tasks.put(task("MINI_TEXT", "我喝茶。 Что я пью?", "Чай", "Кофе"))
        tasks.put(task("SENTENCE_ERROR", "Выберите правильное предложение.", "我喝茶。", "我茶喝。"))
        val preview = parsePhraseImport(root.toString(), 7, cards)
        assertEquals(emptyList<String>(), preview.issues)
        assertEquals(7, preview.phrases.single().exerciseTypes.size)
        assertEquals(6, preview.phrases.single().cardExerciseData.getValue("茶\u0000chá").size)
    }

    @Test fun missingWordsBecomeDraftsWhileAmbiguousReadingsAreReported() {
        val withMissingWord = parsePhraseImport(payload().toString(), 7, cards.dropLast(1))
        assertTrue(withMissingWord.issues.isEmpty())
        assertEquals("чай", withMissingWord.newWords.single().translation)
        assertTrue(withMissingWord.newWords.single().id < 0)
        assertTrue(withMissingWord.newWords.single().id in withMissingWord.phrases.single().linkedCardIds)
        val root = payload()
        root.row().getJSONArray("words").getJSONObject(1).remove("pinyin")
        val ambiguous = cards + HanziCard(4, "喝", "hè", "кричать")
        assertTrue(parsePhraseImport(root.toString(), 7, ambiguous).issues.isEmpty())
        // A different letter sequence still needs an explicit reading (synthetic fixture).
        val preview = parsePhraseImport(root.toString(), 7, cards + HanziCard(4, "喝", "hài", "другое чтение"))
        assertTrue(preview.phrases.isEmpty())
        assertTrue(preview.issues.single().contains("несколько чтений"))
    }

    @Test fun oldJsonStillLinksExistingWordsButNewWordsNeedTheirOwnTranslation() {
        val root = payload()
        root.row().getJSONArray("words").getJSONObject(2).remove("translation")
        assertEquals(1, parsePhraseImport(root.toString(), 7, cards).phrases.size)
        val incomplete = parsePhraseImport(root.toString(), 7, cards.dropLast(1))
        assertTrue(incomplete.phrases.isEmpty())
        assertTrue(incomplete.issues.single().contains("translation"))
        assertTrue(incomplete.newWords.isEmpty())
        assertTrue(phraseImportAiPrompt(AppLanguage.RUSSIAN).contains("\"translation\":\"чай\""))
    }

    @Test fun brokenSegmentationAndMalformedJsonAreRejected() {
        val root = payload()
        root.row().getJSONArray("words").remove(1)
        assertTrue(parsePhraseImport(root.toString(), 7, cards).phrases.isEmpty())
        assertTrue(parsePhraseImport(root.toString(), 7, emptyList()).newWords.isEmpty())
        assertTrue(parsePhraseImport("not json", 7, cards).issues.isNotEmpty())
        assertTrue(parsePhraseImport(payload().put("version", 99).toString(), 7, cards).phrases.isEmpty())
    }

    @Test fun fencedJsonAndRepeatedWordsWorkButWrongOrderFragmentsAreIgnored() {
        val root = payload()
        root.row().put("content", "我喝茶，喝茶。")
        root.row().getJSONArray("words").put(JSONObject("""{"hanzi":"喝","pinyin":"hē"}"""))
            .put(JSONObject("""{"hanzi":"茶","pinyin":"chá"}"""))
        root.row().put("exercises", JSONArray("""[{"type":"SENTENCE_ORDER","orderingTokens":["茶","喝","我"]}]"""))
        val preview = parsePhraseImport("```json\n$root\n```", 7, cards)
        assertEquals(1, preview.issues.size)
        assertEquals(listOf("我", "喝", "茶", "喝", "茶"), preview.phrases.single().exerciseData.getValue(ExerciseType.SENTENCE_ORDER).orderingTokens)
    }

    @Test fun reimportEnrichesTextImportedPhraseWithoutResettingSharedProgress() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val setId = db.createSet("Prepared import ${System.nanoTime()}", "")
        try {
            val catalog = db.getTextImportCards()
            val root = payload()
            val words = root.row().getJSONArray("words")
            val actualCards = (0 until words.length()).map { index ->
                val word = words.getJSONObject(index)
                catalog.first { it.hanzi == word.getString("hanzi") && it.pinyin == word.getString("pinyin") }
            }
            db.importRecognizedText(setId, actualCards.map { it.id }, listOf(ImportedTextPhrase("我喝茶。", "wǒ hē chá", actualCards.map { it.id })))
            val oldId = db.getPhrases(setId).single().id
            db.recordPhraseAnswer(oldId, true)
            db.recordPhraseAnswer(oldId, true)
            val batch = parsePhraseImport(root.toString(), setId, catalog)
            assertTrue(batch.issues.isEmpty())
            val result = db.importPreparedPhrases(setId, batch.phrases, "ru")
            assertEquals(PhraseImportResult(0, 1), result)
            assertEquals(oldId, db.getPhrases(setId).single().id)
            assertEquals(2, db.getPhraseLearningStreaks()[oldId])
            assertEquals("Я пью чай.", db.getPhrases(setId).single().translation)
            assertTrue(ExerciseType.SENTENCE_GAP in db.getPhrases(setId).single().exerciseTypes)
            assertEquals(listOf("我", "喝", "茶"), db.getPhrases(setId).single()
                .exerciseData.getValue(ExerciseType.SENTENCE_ORDER).orderingTokens)
            val english = batch.phrases.map { it.copy(translation = "I drink tea.", cardExerciseData = emptyMap()) }
            db.importPreparedPhrases(setId, english, "en")
            assertEquals("Я пью чай.", db.getPhrases(setId, "ru").single().translation)
            assertEquals("I drink tea.", db.getPhrases(setId, "en").single().translation)
            assertFalse(db.getPhrases(setId, "en").single().cardExerciseData.isEmpty())
            assertEquals(2, db.getPhraseLearningStreaks()[oldId])
            assertEquals(actualCards.map { it.id }.toSet(), db.getSetCardIds(setId))
        } finally { db.deleteSet(setId); db.close() }
    }

    @Test fun newWordIsCreatedOnceAndLinkedToEveryPhraseAndDictionaryWithoutResettingProgress() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val setId = db.createSet("New words ${System.nanoTime()}", "")
        val otherSetId = db.createSet("Shared words ${System.nanoTime()}", "")
        try {
            val root = payload()
            val first = root.row().put("content", "我喝星雾茶。")
            first.getJSONArray("words").getJSONObject(2).put("hanzi", "星雾茶").put("pinyin", "xīng wù chá").put("translation", "звёздный туманный чай")
            val exercise = first.getJSONArray("exercises").getJSONObject(0)
            exercise.getJSONObject("target").put("hanzi", "星雾茶").put("pinyin", "xīng wù chá")
            exercise.put("correct", "星雾茶").put("options", JSONArray(listOf("星雾茶", "书", "车")))
            val second = JSONObject(first.toString()).put("content", "我喝星雾茶，喝星雾茶。")
            second.getJSONArray("words").put(JSONObject(first.getJSONArray("words").getJSONObject(1).toString()))
                .put(JSONObject(first.getJSONArray("words").getJSONObject(2).toString()))
            root.getJSONArray("phrases").put(second)
            val preview = parsePhraseImport(root.toString(), setId, db.getTextImportCards())
            assertTrue(preview.issues.toString(), preview.issues.isEmpty())
            assertEquals(1, preview.newWords.size)
            assertEquals(PhraseImportResult(2, 0, 1), db.importPreparedPhrases(setId, preview.phrases, "ru", preview.newWords))
            val word = db.getCards(setId).single { it.hanzi == "星雾茶" }
            assertEquals("звёздный туманный чай", word.translation)
            assertEquals(ru.kuzmin.hanzi.training.CardStatus.NEW, db.getScheduledCards(setId).single { it.cardId == word.id }.status)
            assertTrue(db.getPhrases(setId).all { word.id in it.linkedCardIds && it.linkedCardIds.all { id -> id > 0 } })
            assertTrue(db.getPhrases(setId).all { "星雾茶\u0000xīngwùchá" in it.cardExerciseData })
            val phraseId = db.getPhrases(setId).first().id
            db.recordPhraseAnswer(phraseId, true)
            db.recordAnswer(word.id, true)
            // Importing even the stale preview resolves its temporary IDs against the live catalogue.
            assertEquals(PhraseImportResult(0, 2, 0), db.importPreparedPhrases(setId, preview.phrases, "ru", preview.newWords))
            assertEquals(1, db.getPhraseLearningStreaks()[phraseId])
            assertEquals(1, db.getCards(setId).single { it.id == word.id }.correctAnswers)
            val secondDictionary = parsePhraseImport(root.toString(), otherSetId, db.getTextImportCards())
            assertTrue(secondDictionary.newWords.isEmpty())
            db.importPreparedPhrases(otherSetId, secondDictionary.phrases, "ru", secondDictionary.newWords)
            assertEquals(word.id, db.getCards(otherSetId).single { it.hanzi == "星雾茶" }.id)
            assertEquals(1, db.getCards(otherSetId).single { it.id == word.id }.correctAnswers)
        } finally { db.deleteSet(otherSetId); db.deleteSet(setId); db.close() }
    }
}
