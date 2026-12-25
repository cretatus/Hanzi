package ru.kuzmin.hanzi.training

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.SequentialPhraseStep
import ru.kuzmin.hanzi.data.cardHanziKey

class SequentialPhraseTest {
    @Test fun learnedCorrectAnswersDoNotIncreaseBalance() {
        assertEquals(0,sequentialPhraseBalanceEvent(1,1,mapOf(1L to 5),setOf(1L)).change)
        assertEquals(1,sequentialPhraseBalanceEvent(2,2,mapOf(2L to 3),setOf(1L)).change)
        assertEquals(-8,sequentialPhraseBalanceEvent(1,2,mapOf(1L to 5,2L to 3),setOf(1L)).change)
    }
    @Test fun optimizedSelectionPreservesSimilarityAndAvailability() {
        val pool = (0 until 150).map { i ->
            HanziCard((i + 1).toLong(), "学${(0x4e00 + i).toChar()}", "xué $i", "слово $i")
        } + listOf(HanziCard(200,"学生","xuéshēng","слово 0; ученик"),
            HanziCard(201,"学一","xué yī","другое значение"))
        val words = listOf(pool[0].hanzi, pool[30].hanzi, pool[0].hanzi)
        fun original(seed: Int): List<SequentialPhraseStep> {
            val random = Random(seed)
            return words.map { word ->
                val target = pool.first { cardHanziKey(it.hanzi) == word }
                val similar = similarWords(target, pool, 4, random = random).toMutableList()
                for (candidate in pool.shuffled(random)) {
                    if (similar.size >= 4) break
                    if (candidate.id != target.id && cardHanziKey(candidate.hanzi) != cardHanziKey(target.hanzi) &&
                        candidate.translation.isNotBlank() && !matchingGlossesOverlap(candidate.translation, target.translation) &&
                        similar.none { cardHanziKey(it.hanzi) == cardHanziKey(candidate.hanzi) || matchingGlossesOverlap(it.translation, candidate.translation) }) similar += candidate
                }
                SequentialPhraseStep(target, (listOf(target) + similar).shuffled(random))
            }
        }
        for (seed in 0..3) assertEquals(original(seed), sequentialPhraseSteps(words, emptyList(), pool, Random(seed)))
        assertTrue(sequentialPhraseAvailable(words, emptyList(), pool))
        assertFalse(sequentialPhraseAvailable(listOf(words[0], "不存在"), emptyList(), pool))
        assertFalse(sequentialPhraseAvailable(listOf(words[0], words[0]), emptyList(), listOf(pool[0])))
    }

    @Test fun balanceIncludesBothResetCountersAndRepeatedWords() {
        val events = listOf(
            sequentialPhraseBalanceEvent(1, 2, mapOf(1L to 3, 2L to 2)),
            sequentialPhraseBalanceEvent(1, 1, emptyMap()),
            sequentialPhraseBalanceEvent(2, 2, emptyMap()),
            sequentialPhraseBalanceEvent(1, 1, emptyMap()),
        )
        assertEquals(-2, events.sumOf { it.change })
        assertEquals(3, events.first().leftLost)
        assertEquals(2, events.first().rightLost)
    }

    @Test fun choosesKnownWordsInOrderAndKeepsRepeatedWords() {
        val a = HanziCard(1, "我", "wǒ", "я")
        val b = HanziCard(2, "看", "kàn", "смотреть")
        val c = HanziCard(3, "看见", "kànjiàn", "видеть")
        val steps = sequentialPhraseSteps(listOf("我", "看", "看"), listOf(a, b), listOf(a, b, c), Random(1))!!
        assertEquals(listOf(1L, 2L, 2L), steps.map { it.target.id })
        assertTrue(steps.all { it.options.any { option -> option.id == it.target.id } && it.options.size >= 2 })
        assertEquals(null, sequentialPhraseSteps(listOf("我", "未知"), listOf(a), listOf(a, b), Random(1)))
    }
}
