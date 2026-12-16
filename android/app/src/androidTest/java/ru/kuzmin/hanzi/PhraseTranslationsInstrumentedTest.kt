package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.AppLanguage
import ru.kuzmin.hanzi.data.HanziDatabase

/** Ensures the bundled HSK-1 examples are localised independently of the UI language. */
class PhraseTranslationsInstrumentedTest {
    @Test
    fun hskThreeMultiCardPhraseKeepsExerciseDataSeparateForEachCard() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase("hanzi.db")
        val database = HanziDatabase(context)
        val phrase = database.getAllPhrases().first { it.textKey == "H3_STUDY_01" }

        assertTrue(phrase.linkedHanzi.containsAll(listOf("考试", "认真")))
        val exam = phrase.cardExerciseData.getValue("考试\u0000kǎoshì")
        val careful = phrase.cardExerciseData.getValue("认真\u0000rènzhēn")
        assertEquals("考试", exam.getValue(ru.kuzmin.hanzi.data.ExerciseType.SENTENCE_GAP).correct)
        assertEquals("认真", careful.getValue(ru.kuzmin.hanzi.data.ExerciseType.SENTENCE_GAP).correct)
        assertEquals(7, exam.size)
        assertEquals(7, careful.size)
    }

    @Test
    fun hskOnePhraseSeedUsesOnlyHskOneVocabulary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val hskSeed = JSONObject(context.assets.open("system_catalog.json").bufferedReader().use { it.readText() }).getJSONArray("sets")
        val hskOne = (0 until hskSeed.length()).map(hskSeed::getJSONObject).first { it.getString("name") == "HSK-1" }
        val words = hskOne.getJSONArray("cards").let { cards ->
            (0 until cards.length()).map { cards.getJSONObject(it).getString("hanzi") }.sortedByDescending(String::length)
        }
        val phrases = JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("hsk1_phrases_seed.json").bufferedReader().use { it.readText() }).getJSONArray("phrases")

        repeat(phrases.length()) { index ->
            val phrase = phrases.getJSONObject(index)
            val declaredWords = phrase.getJSONArray("words")
            repeat(declaredWords.length()) { wordIndex ->
                assertTrue("${phrase.getString("textKey")}: undeclared HSK-1 word ${declaredWords.getString(wordIndex)}", declaredWords.getString(wordIndex) in words)
            }
            val content = phrase.getString("content")
            var position = 0
            while (position < content.length) {
                val character = content[position]
                if (character !in '\u3400'..'\u9fff') {
                    position++
                    continue
                }
                val matchedWord = words.firstOrNull { content.startsWith(it, position) }
                assertTrue("${phrase.getString("textKey")}: HSK-1 does not contain '${content.substring(position)}'", matchedWord != null)
                position += matchedWord!!.length
            }
        }
    }

    @Test
    fun hskOnePhrasesHaveRussianAndEnglishTranslations() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val hskOne = database.getSets().first { it.name == "HSK-1" }

        val russian = database.getPhrases(hskOne.id, AppLanguage.RUSSIAN.code)
        val english = database.getPhrases(hskOne.id, AppLanguage.ENGLISH.code)

        assertTrue(russian.isNotEmpty())
        assertEquals(russian.size, english.size)

        val russianGreeting = russian.first { it.textKey == "H1_INTRO_01" && it.number == 1 }
        val englishGreeting = english.first { it.textKey == "H1_INTRO_01" && it.number == 1 }
        assertEquals("Здравствуйте! Я учитель.", russianGreeting.translation)
        assertEquals("Hello! I am a teacher.", englishGreeting.translation)
    }

    @Test
    fun hskCurriculumOverridesGeneralDictionaryMeaning() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val hskOne = database.getSets().first { it.name == "HSK-1" }
        val englishCards = database.getCards(hskOne.id, AppLanguage.ENGLISH.code)

        // 本 has other dictionary senses; HSK-1 teaches its book-classifier sense.
        assertEquals("measure word for books", englishCards.first { it.hanzi == "本" }.translation)
        assertEquals("one hundred", englishCards.first { it.hanzi == "百" }.translation)
    }

    @Test
    fun hskOneEnglishCardsDoNotExposeGeneralDictionaryMetadata() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val hskOne = database.getSets().first { it.name == "HSK-1" }
        val forbiddenMetadata = Regex("(?i)(\\(bound form\\)|\\bsurname\\b|\\bvariant of\\b|\\bold variant\\b|\\berhua variant\\b|\\barchaic\\b)")
        val unsuitable = database.getCards(hskOne.id, AppLanguage.ENGLISH.code)
            .filter { forbiddenMetadata.containsMatchIn(it.translation) }

        assertTrue("HSK translations must show the taught meaning, not a general dictionary label: $unsuitable", unsuitable.isEmpty())
    }
}
