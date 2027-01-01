package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

class SimilarWordsTest {
    private fun card(id: Long, hanzi: String, pinyin: String, translation: String) =
        HanziCard(id, hanzi, pinyin, translation)

    @Test fun respectsLimitAndExcludesTargetAndSameHanzi() {
        val target = card(0, "好", "hǎo", "хороший")
        val pool = listOf(
            target,
            card(1, "好", "hǎo", "друг"),
            card(2, "你", "nǐ", "ты"),
            card(3, "我", "wǒ", "я"),
            card(4, "他", "tā", "он"),
        )
        val result = similarWords(target, pool, limit = 2, pinyin = false, random = Random(1))
        assertEquals(2, result.size)
        assertTrue(result.none { it.id == target.id })
        assertTrue(result.none { it.hanzi == "好" })
    }

    @Test fun prefersSameLengthDistractor() {
        val target = card(0, "好", "hǎo", "хороший")
        val pool = listOf(
            card(1, "朋友", "péng you", "друг"),
            card(2, "你", "nǐ", "ты"),
        )
        val result = similarWords(target, pool, limit = 1, pinyin = false, random = Random(1))
        assertEquals(1, result.size)
        assertEquals("你", result.single().hanzi)
    }

    @Test fun returnsEmptyWhenNoEligibleCandidates() {
        val target = card(0, "好", "hǎo", "хороший")
        val pool = listOf(card(1, "好", "hǎo", "друг"))
        assertTrue(similarWords(target, pool, limit = 4, pinyin = false, random = Random(1)).isEmpty())
    }
}
