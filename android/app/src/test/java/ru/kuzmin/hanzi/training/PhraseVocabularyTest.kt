package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.random.Random
import ru.kuzmin.hanzi.data.*

class PhraseVocabularyTest {
    @Test fun phraseAvailabilityRequiresKnownWordsAndAUsableCardToken() {
        val card = HanziCard(1, "茶", "chá", "чай")
        val phrase = DictionaryPhrase(setId=1,textKey="available",number=1,content="我喝茶。",
            pinyin="",translation="",construction="")
        assertFalse(phraseAssemblyAvailableForCard(phrase, PhraseVocabulary(listOf("我", "茶")), card))
        assertTrue(phraseAssemblyAvailableForCard(phrase, PhraseVocabulary(listOf("我", "喝", "茶")), card))
        assertFalse(phraseAssemblyAvailableForCard(phrase, PhraseVocabulary(listOf("我", "喝", "茶")),
            HanziCard(2, "水", "shuǐ", "вода")))
        val single = phrase.copy(content="茶。")
        assertFalse(phraseAssemblyAvailableForCard(single, PhraseVocabulary(listOf("茶")), card))
    }

    @Test fun importedBoundariesRescueKnownWordsWhenGreedySplitReachesUnknownSuffix() {
        val vocabulary=PhraseVocabulary(listOf("心寒","的","话语","的话"))
        val phrase=DictionaryPhrase(setId=1,textKey="boundary",number=1,content="心寒的话语。",pinyin="",translation="",construction="",
            exerciseData=mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("","心寒的话语",orderingTokens=listOf("心寒","的","话语"))))
        assertNull(vocabulary.words(phrase.content))
        assertEquals(listOf("心寒","的","话语"),phraseAssemblyWords(phrase,vocabulary))
        assertEquals(listOf("心寒","的","话语"),phraseAssemblyWordsForCard(phrase,vocabulary,HanziCard(1,"话语","huàyǔ","слова")))
        assertNull(phraseAssemblyWords(phrase,PhraseVocabulary(listOf("心寒","的","的话"))))
    }
    @Test fun cardSpecificBoundariesAreSharedByOrdinaryAndRepairAssembly() {
        val card=HanziCard(1,"茶","chá","чай")
        val phrase=DictionaryPhrase(setId=1,textKey="card-boundary",number=1,content="我喝茶。",pinyin="",translation="",construction="",
            cardExerciseData=mapOf(phraseAssemblyCardKey(card) to mapOf(ExerciseType.SENTENCE_ORDER to
                PhraseExerciseData("","我喝茶",orderingTokens=listOf("我","喝","茶")))))
        val vocabulary=PhraseVocabulary(listOf("我","喝","茶","喝茶"))
        assertEquals(listOf("我","喝茶"),vocabulary.words(phrase.content))
        assertEquals(listOf("我","喝","茶"),phraseAssemblyWordsForCard(phrase,vocabulary,card))
    }
    @Test fun usesLongestKnownWordAndIgnoresPunctuationAndSourceSuffixes() {
        val vocabulary = PhraseVocabulary(listOf(" 我 ", "喜欢", "中", "中国", "国", "茶2", ""))
        assertEquals(listOf("我", "喜欢", "中国", "茶"), vocabulary.words("我喜欢中国茶。"))
        assertNull(vocabulary.words("我喝茶。"))
        assertNull(vocabulary.words("!? abc 123"))
    }

    @Test fun preservesGreedyRuleWithoutIntroducingNewFallbackSplits() {
        val vocabulary = PhraseVocabulary(listOf("研究", "研究生", "生命", "命"))
        assertEquals(listOf("研究生", "命"), vocabulary.words("研究生命"))
        assertNull(PhraseVocabulary(listOf("研究", "研究生", "生命")).words("研究生命"))
    }

    @Test fun reusesSegmentsButFreshSnapshotRechecksPreviouslyUnknownPhrases() {
        val before = PhraseVocabulary(listOf("我", "茶"))
        assertNull(before.words("我喝茶。"))
        assertNull(before.words("我喝茶。"))
        val after = PhraseVocabulary(listOf("我", "喝", "茶"))
        val result = after.words("我喝茶。")
        assertEquals(listOf("我", "喝", "茶"), result)
        assertSame(result, after.words("我喝茶。"))
        assertNull(before.words("我喝茶。"))
        assertEquals(listOf("我", "喝", "茶", "茶"), after.words("我喝茶茶。"))
    }

    @Test fun matchesPreviousAlgorithmAcrossOverlappingVocabularies() {
        val random = Random(428)
        repeat(40) {
            val known = List(35) {
                List(random.nextInt(1, 5)) { "甲乙丙丁"[random.nextInt(4)] }.joinToString("")
            }
            val sorted = known.distinct().sortedByDescending(String::length)
            val vocabulary = PhraseVocabulary(known)
            repeat(30) {
                val text = List(random.nextInt(1, 18)) { "甲乙丙丁戊"[random.nextInt(5)] }.joinToString("")
                val result = mutableListOf<String>()
                var offset = 0
                while (offset < text.length) {
                    val word = sorted.firstOrNull { text.startsWith(it, offset) } ?: break
                    result += word
                    offset += word.length
                }
                assertEquals(if (offset == text.length) result else null, vocabulary.words(text))
            }
        }
    }
}
