package ru.kuzmin.hanzi.training

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.SequentialPhraseStep
import ru.kuzmin.hanzi.data.cardHanziKey

class SequentialPhraseTest {
    @Test fun drawingChainKeepsWordsAndRequiresStrokeDataForEveryGlyph() {
        val a = HanziCard(1, "我", "wǒ", "я")
        val b = HanziCard(2, "学习", "xuéxí", "учиться")
        val other = HanziCard(3, "学习", "xuéxí", "другой перевод")
        val words = listOf("我", "学习", "我")
        val steps = drawnPhraseSteps(words, listOf(a,b), listOf(other), setOf("我","学","习"))!!
        assertEquals(listOf(1L,2L,1L), steps.map { it.target.id })
        assertTrue(steps.all { it.options == listOf(it.target) })
        assertNull(drawnPhraseSteps(words, listOf(a,b), emptyList(), setOf("我","学")))
        assertEquals(3, DRAWING_CHAIN_HINT_AFTER_ERRORS)
    }

    @Test fun drawingChainPenalizesHintsNotStrokeRetries() {
        val scheduler = CardScheduler(SchedulerConfig(correctAnswersPerCycle=5,reviewStartingCorrectAnswers=3))
        val active = ScheduledCard(1, CardStatus.LEARNING, cycleCorrect=4)
        val failed = scheduler.answerDrawnPhraseWord(active, 2, 1000, false)
        assertEquals(2, failed.cycleCorrect)
        assertEquals(1, failed.totalErrors)
        assertEquals(0, scheduler.answerDrawnPhraseWord(active, 10, 1000, false).cycleCorrect)
        val correct = scheduler.answerDrawnPhraseWord(active.copy(cycleCorrect=2), 0, 1000, false)
        assertEquals(3, correct.cycleCorrect)
        assertEquals(0, correct.totalErrors)
    }

    @Test fun firstHintEndsLearnedTimerAndRemainingHintsReduceReviewCredit() {
        val scheduler = CardScheduler(SchedulerConfig(correctAnswersPerCycle=5,reviewStartingCorrectAnswers=3))
        val learned = ScheduledCard(1, CardStatus.REVIEW_WAITING,nextReviewAt=100000,reviewIntervalMillis=100000)
        assertEquals(3, scheduler.answerDrawnPhraseWord(learned, 1, 1000, true).cycleCorrect)
        val failed = scheduler.answerDrawnPhraseWord(learned, 2, 1000, true)
        assertEquals(CardStatus.LEARNING, failed.status)
        assertEquals(2, failed.cycleCorrect)
        assertEquals(0L, failed.nextReviewAt)
        assertEquals(2, scheduler.answerDrawnPhraseWord(failed, 0, 1001, true).cycleCorrect)
        assertEquals(CardStatus.REVIEW_WAITING, scheduler.answerDrawnPhraseWord(learned, 0, 1000, true).status)
    }
    @Test fun finalAnswerKeepsChoicesUntilNext() {
        val navigation = ru.kuzmin.hanzi.SequentialPhraseNavigation()
        navigation.solved.value = true
        assertFalse(navigation.next(1))
        assertEquals(1, navigation.index.intValue)
        assertFalse(navigation.finished.value)
        navigation.solved.value = true
        assertFalse(navigation.finished.value)
        assertTrue(navigation.next(1))
        assertTrue(navigation.finished.value)
        assertFalse(navigation.next(1))
    }
    @Test fun previouslyLearnedWordKeepsTwoMissingPointsAfterCorrectingChain() {
        val scheduler = CardScheduler(SchedulerConfig(correctAnswersPerCycle=5,reviewStartingCorrectAnswers=3))
        val learned = ScheduledCard(1,CardStatus.REVIEW_WAITING,nextReviewAt=100000,reviewIntervalMillis=100000)
        val failed = scheduler.answerSequentialChoice(learned,false,1000,true)
        assertEquals(3,failed.cycleCorrect)
        val corrected = scheduler.answerSequentialChoice(failed,true,1001,true)
        assertEquals(CardStatus.LEARNING,corrected.status)
        assertEquals(3,corrected.cycleCorrect)
        assertEquals(3,scheduler.answerSequentialChoice(corrected,true,1002,true).cycleCorrect)
        assertEquals(0,sequentialPhraseBalanceEvent(1,1,mapOf(1L to 3),emptySet(),previouslyLearned=setOf(1L)).change)
        assertEquals(4,scheduler.answerSequentialChoice(corrected,true,1003,false).cycleCorrect)
    }
    @Test fun learnedCorrectAnswersDoNotIncreaseBalance() {
        assertEquals(0,sequentialPhraseBalanceEvent(1,1,mapOf(1L to 5),setOf(1L)).change)
        assertEquals(1,sequentialPhraseBalanceEvent(2,2,mapOf(2L to 3),setOf(1L)).change)
        assertEquals(-3,sequentialPhraseBalanceEvent(1,2,mapOf(1L to 5,2L to 3),setOf(1L)).change)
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

    @Test fun balanceIncludesBothPenaltiesAndRepeatedWords() {
        val events = listOf(
            sequentialPhraseBalanceEvent(1, 2, mapOf(1L to 3, 2L to 2)),
            sequentialPhraseBalanceEvent(1, 1, emptyMap()),
            sequentialPhraseBalanceEvent(2, 2, emptyMap()),
            sequentialPhraseBalanceEvent(1, 1, emptyMap()),
        )
        assertEquals(1, events.sumOf { it.change })
        assertEquals(1, events.first().leftLost)
        assertEquals(1, events.first().rightLost)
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

    @Test fun audioChainExcludesHomophonesAndToneOnlyTwinsFromChoices() {
        val t = HanziCard(1, "甲乙", "bù yì", "первый")
        val h = HanziCard(2, "丙丁", "bù yì", "второй перевод")
        val toneTwin = HanziCard(3, "戊己", "bú yí", "третий перевод")
        val w2 = HanziCard(8, "今天", "jīntiān", "сегодня")
        val others = listOf(
            HanziCard(4, "学习", "xuéxí", "учиться"),
            HanziCard(5, "工作", "gōngzuò", "работать"),
            HanziCard(6, "朋友", "péngyou", "друг"),
            HanziCard(7, "吃饭", "chīfàn", "есть пищу"),
        )
        val pool = listOf(t, h, toneTwin, w2) + others
        for (seed in 0..15) {
            val steps = sequentialPhraseSteps(listOf("甲乙", "今天"), listOf(t, w2), pool, Random(seed), audio = true)!!
            for (step in steps) {
                assertTrue(step.options.any { it.id == step.target.id })
                assertEquals(step.options.size, step.options.map { ru.kuzmin.hanzi.data.cardReadingKey(it.pinyin) }.toSet().size)
                assertTrue(step.options.none { it.id != step.target.id &&
                    ru.kuzmin.hanzi.data.cardReadingKey(it.pinyin) == ru.kuzmin.hanzi.data.cardReadingKey(step.target.pinyin) })
            }
            assertTrue(steps.first().options.none { it.id == h.id || it.id == toneTwin.id })
        }
    }

    @Test fun audioChainDeclinesWhenTooFewSoundDistinctDistractors() {
        val t = HanziCard(1, "甲乙", "bù yì", "первый")
        val h = HanziCard(2, "丙丁", "bù yì", "второй перевод")
        val w2 = HanziCard(8, "今天", "jīntiān", "сегодня")
        val pool = listOf(t, h, w2)
        assertNull(sequentialPhraseSteps(listOf("甲乙", "今天"), listOf(t, w2), pool, Random(1), audio = true))
        assertNotNull(sequentialPhraseSteps(listOf("甲乙", "今天"), listOf(t, w2), pool, Random(1), audio = false))
    }
}
