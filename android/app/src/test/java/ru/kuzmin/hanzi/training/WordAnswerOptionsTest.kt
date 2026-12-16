package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

class WordAnswerOptionsTest {
    private fun card(id: Long, hanzi: String, pinyin: String = "p$id") = HanziCard(id, hanzi, pinyin, "перевод$id")

    @Test fun largeDictionaryStopsExpensiveCandidateChecksAsSoonAsFourAnswersAreFound() {
        val correct=HanziCard(0,"词","cí","ключевое")
        val pool=(1..5000).map { HanziCard(it.toLong(),"甲"+(0x4e00+it).toChar(),"p$it","значение$it") }
        var evaluated=0
        val chosen=selectWordAnswerCards(correct,ExerciseType.HANZI_TO_TRANSLATION,{ evaluated++; it.translation },
            emptyList(),pool,pool,{ error("Local pool is sufficient") },random=Random(72))
        assertEquals(4,chosen.size)
        assertTrue("Evaluate just the selected answers, not 5000 rows: $evaluated",evaluated<=6)
    }

    @Test fun repairSelectionPreservesSimilarityRankingBeforeRandomizingButtonPositions() {
        val correct=card(1,"头脑")
        val ranked=listOf(card(2,"街头"),card(3,"点头"),card(4,"头发"),card(5,"开头"),card(6,"学校"))
        val selected=selectWordAnswerCards(correct,ExerciseType.TRANSLATION_TO_HANZI,{ it.hanzi },
            emptyList(),emptyList(),ranked,{ ranked },preserveCandidateOrder=true)
        assertEquals(ranked.take(4).map { it.id },selected.map { it.id })
    }

    @Test fun equalLengthGlobalWordsWinBeforeShorterStackWordsRegardlessOfPinyinSpaces() {
        val correct = card(1, "图书馆", "túshūguǎn")
        val short = listOf(card(2, "书", "shū"), card(3, "学生", "xué sheng"))
        val global = listOf(card(4, "电影院", "diàn yǐng yuàn"), card(5, "洗手间", "xǐshǒujiān"),
            card(6, "自行车", "zì xíng chē"), card(7, "服务员", "fúwùyuán"))
        for (type in listOf(ExerciseType.PINYIN_TO_HANZI, ExerciseType.AUDIO_TO_HANZI,
            ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_HANZI)) {
            val chosen = selectWordAnswerCards(correct, type, { it.hanzi }, short, short, short, { global }, random = Random(1))
            assertEquals(global.map { it.id }.toSet(), chosen.map { it.id }.toSet())
            assertTrue(chosen.all { it.hanzi.length == 3 })
        }
    }

    @Test fun wholeDrillAndItsWrittenAliasesAreExcludedInEverySourceAndLengthFallback() {
        val correct = card(1, "图书馆")
        val upcoming = card(2, "学生")
        val alias = card(3, "学生1", "xuésheng")
        val completed = card(4, "书")
        val outside = (5L..8L).map { card(it, listOf("猫", "狗", "鸟", "鱼")[(it - 5).toInt()]) }
        val pool = listOf(upcoming, alias, completed) + outside
        val chosen = selectWordAnswerCards(correct, ExerciseType.PINYIN_TO_HANZI, { it.hanzi }, pool, pool, pool,
            { pool }, setOf("图书馆", "学生", "书"), Random(2))
        assertEquals(outside.map { it.id }.toSet(), chosen.map { it.id }.toSet())
    }

    @Test fun listeningFilterSurvivesAllExpandedFallbackTiers() {
        val correct = card(1, "常", "cháng")
        val forbidden = listOf(card(2, "唱", "chàng"), card(3, "长", "cháng"))
        val allowed = listOf(card(4, "灯", "dēng"), card(5, "起", "qǐ"), card(6, "水", "shuǐ"), card(7, "茶", "chá"))
        val chosen = selectWordAnswerCards(correct, ExerciseType.AUDIO_TO_HANZI, { it.hanzi }, forbidden, forbidden,
            forbidden, { forbidden + allowed })
        assertEquals(allowed.map { it.id }.toSet(), chosen.map { it.id }.toSet())
    }

    @Test fun fullEqualLengthLocalPoolDoesNotReadGlobalDatabaseAndKeepsSourceQuotas() {
        val correct = card(1, "我")
        val rotation = listOf(card(2, "你"), card(3, "他"), card(4, "她"))
        val sameSet = listOf(card(5, "水"), card(6, "茶"), card(7, "酒"))
        val chosen = selectWordAnswerCards(correct, ExerciseType.TRANSLATION_TO_HANZI, { it.hanzi }, rotation,
            sameSet, emptyList(), { error("No fallback query for a complete local pool") })
        assertEquals(2, chosen.count { it in rotation })
        assertEquals(2, chosen.count { it in sameSet })
    }

    @Test fun listeningRejectsToneOnlyDifferencesAndHomophones() {
        for (type in listOf(ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION)) {
            for (pinyin in listOf("chàng", "chāng", "chang3", " CHANG ", "cháng")) {
                assertFalse(isDistinctListeningAnswer(type, "cháng", pinyin))
            }
            assertFalse(isDistinctListeningAnswer(type, "xué xí", "xue2xi3"))
            assertTrue(isDistinctListeningAnswer(type, "cháng", "chēng"))
            assertTrue(isDistinctListeningAnswer(type, "lǜ", "lù"))
        }
    }

    @Test fun nonListeningChoicesKeepToneDifferences() {
        for (type in listOf(ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES,
            ExerciseType.PINYIN_TO_HANZI, ExerciseType.HANZI_TO_TRANSLATION)) {
            assertTrue(isDistinctListeningAnswer(type, "cháng", "chàng"))
        }
    }

    @Test fun shortPinyinPoolIsFilledToFiveUniqueChoices() {
        val options = completeWordAnswerOptions("cǎo", listOf("liáo", "jiù")) {
            sequenceOf("cǎo", "liáo", "jiù", "mǎ", "hē", "shuǐ")
        }
        assertEquals(5, options.size)
        assertEquals(setOf("cǎo", "liáo", "jiù", "mǎ", "hē"), options.toSet())
    }

    @Test fun fullLocalPoolDoesNotLoadFallback() {
        val options = completeWordAnswerOptions("cǎo", listOf("liáo", "jiù", "mǎ", "hē")) {
            error("A full local pool must not query the database")
        }
        assertEquals(5, options.size)
    }

    @Test fun duplicatesCorrectAnswerAndBlankLabelsDoNotReduceChoiceCount() {
        val options = completeWordAnswerOptions("草", listOf("草", "水", "水", "")) {
            sequenceOf(" ", "水", "草", "茶", "人", "山", "火")
        }
        assertEquals(5, options.size)
        assertEquals(setOf("草", "水", "茶", "人", "山"), options.toSet())
    }

    @Test fun fallbackPreferenceIsKeptAndSurplusChoicesAreNotUsed() {
        val options = completeWordAnswerOptions("перевод", listOf("один")) {
            sequenceOf("два", "три", "четыре", "пять")
        }
        assertEquals(setOf("перевод", "один", "два", "три", "четыре"), options.toSet())
    }

    @Test fun insufficientDatabaseDoesNotInventOrDuplicateAnswers() {
        val options = completeWordAnswerOptions("cǎo", listOf("liáo")) {
            sequenceOf("cǎo", "liáo")
        }
        assertEquals(2, options.size)
        assertTrue("cǎo" in options)
    }
}
