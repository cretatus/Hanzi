package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
import ru.kuzmin.hanzi.data.*

class SentenceOrderTaskTest {
    @Test fun indebtedWordsTakeAvailableBlanksWithoutDisplacingAnchor() {
        val task = makeSentenceOrderTask(listOf("甲","乙","丙","丁","戊"),"甲",0,emptyList(),random=Random(1))
        val result = task.prioritizeDebtWords("甲",setOf("丁","戊"),Random(2))
        assertEquals(3,result.answerSize)
        assertEquals(setOf("甲","丁","戊"),result.missingWords)
        assertEquals(result.answerSize,result.tokens.size)
        val tooMany = task.prioritizeDebtWords("甲",setOf("乙","丙","丁","戊"),Random(3))
        assertEquals(3,tooMany.answerSize)
        assertTrue("甲" in tooMany.missingWords)
        assertEquals(2,tooMany.missingWords.count { it != "甲" })
    }
    private fun linkedPhrase(cards: List<HanziCard>) = DictionaryPhrase(setId = 1, textKey = "mastery", number = 1,
        content = "“不行，我一定要借到十万。”", pinyin = "", translation = "", construction = "",
        exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "不行我一定要借到十万",
            orderingTokens = listOf("不行", "我", "一定", "要", "借到", "十万"))), linkedCardIds = cards.map { it.id })

    @Test fun unusedCompoundCannotBlockTheActualLearnedWords() {
        val known = listOf("不行", "我", "一定", "要", "借", "到", "十万").mapIndexed { index, word -> HanziCard(index + 1L, word, "", "") }
        val compound = HanziCard(8, "借到", "", "")
        val alias = HanziCard(9, "一定", "", "")
        val phrase = linkedPhrase(known + compound + alias)
        val vocabulary = PhraseVocabulary(known.map { it.hanzi })
        assertEquals(known.map { it.hanzi }, phraseAssemblyWords(phrase, vocabulary))
        assertEquals(known.map { it.id }, PhraseWordResolver(vocabulary, known, known + compound + alias,
            known.map { it.id }.toSet()).wordIds(phrase))
    }

    @Test fun aCompoundActuallyUsedByTheExerciseIsStillRequired() {
        val known = listOf("不行", "我", "一定", "要", "借", "到", "十万", "借到").mapIndexed { index, word -> HanziCard(index + 1L, word, "", "") }
        val vocabulary = PhraseVocabulary(known.map { it.hanzi })
        val phrase = linkedPhrase(known)
        assertEquals(listOf("不行", "我", "一定", "要", "借到", "十万"), phraseAssemblyWords(phrase, vocabulary))
        val ids = PhraseWordResolver(vocabulary, known, known, known.take(7).map { it.id }.toSet()).wordIds(phrase)!!
        assertTrue(8L in ids)
        assertFalse(5L in ids || 6L in ids)
    }

    @Test fun unlinkedActualWordUsesKnownCardButUnknownTextNeverQualifies() {
        val known = listOf("不行", "我", "一定", "要", "借", "到", "十万").mapIndexed { index, word -> HanziCard(index + 1L, word, "", "") }
        val vocabulary = PhraseVocabulary(known.map { it.hanzi })
        val phrase = linkedPhrase(known.take(1))
        val resolver = PhraseWordResolver(vocabulary, known, known, known.map { it.id }.toSet())
        assertEquals(known.map { it.id }, resolver.wordIds(phrase))
        assertNull(resolver.wordIds(phrase.copy(content = "未知")))
    }

    private val words = listOf("我", "想", "喝", "茶", "你", "想", "喝", "水", "吗")
    private fun task(streak: Int, source: String = "我想喝茶，你想喝水吗？") =
        makeSentenceOrderTask(words, "想", streak, listOf("他", "她", "饭", "好", "不", "我", "他"), source, Random(17))
    private fun solution(task: SentenceOrderTask) = task.correctTokens.filterIndexed { index, _ -> index in task.missingIndices }

    @Test fun gapsGrowFromThreeToWholeSentenceBeforeDistractorsAppear() {
        for (streak in 0..15) {
            val task = task(streak)
            assertEquals(minOf(3 + streak, words.size), task.answerSize)
            assertEquals((streak - 6).coerceIn(0, 5), task.tokens.size - task.answerSize)
            assertEquals(streak > 6, task.hasDistractors)
            assertTrue(task.missingIndices.any { words[it] == "想" })
            assertTrue(task.isCorrect(solution(task)))
        }
    }

    @Test fun shortSentencesStartAsFullAssemblyAndStillGetDistractors() {
        for (size in 2..3) {
            val initial = makeSentenceOrderTask(words.take(size), "我", 0, listOf("他"), random = Random(0))
            assertTrue(initial.isFullAssembly)
            assertFalse(initial.hasDistractors)
            assertEquals(size, initial.tokens.size)
            val next = makeSentenceOrderTask(words.take(size), "我", 1, listOf("他"), random = Random(0))
            assertEquals(size + 1, next.tokens.size)
            assertTrue(next.hasDistractors)
        }
    }

    @Test fun noDistractorsWhenVocabularyCannotProvideAnyEvenAtHighStreak() {
        val task = makeSentenceOrderTask(words, "我", 20, words, random = Random(0))
        assertTrue(task.isFullAssembly)
        assertFalse(task.hasDistractors)
        assertEquals(6, task.difficultyLevel)
        val easier = makeSentenceOrderTask(words, "我", sentenceOrderLevelAfterAnswer(task.difficultyLevel, words.size, false), words, random = Random(0))
        assertEquals(7, easier.answerSize)
        val limited = makeSentenceOrderTask(words, "我", 100, listOf("他"), random = Random(0))
        assertEquals(7, limited.difficultyLevel)
        val withoutExtra = makeSentenceOrderTask(words, "我", sentenceOrderLevelAfterAnswer(limited.difficultyLevel, words.size, false), listOf("他"), random = Random(0))
        assertEquals(8, withoutExtra.answerSize)
        assertFalse(withoutExtra.hasDistractors)
    }

    @Test fun templatePreservesContextPunctuationAndFillsOnlyMissingPositions() {
        val task = task(0)
        assertEquals(3, Regex("\\[_]").findAll(task.template(emptyList())).count())
        assertTrue(task.template(emptyList()).endsWith("？"))
        assertTrue(task.template(emptyList()).contains("，"))
        assertEquals(2, Regex("\\[_]").findAll(task.template(solution(task).take(1))).count())
        assertEquals(task.sourceText, task.template(solution(task)))
        assertFalse(task.isCorrect(emptyList()))
        assertFalse(task.isCorrect(solution(task).reversed()))
    }

    @Test fun fullAssemblyAndUndoKeepPunctuationAndCompactGaps() {
        val task = task(20)
        val chosen = solution(task)
        assertEquals(task.sourceText, task.template(chosen))
        assertEquals("我想喝茶，你想喝水[_]？", task.template(chosen.dropLast(1)))
        assertEquals("我想喝茶，你想喝[_][_]？", task.template(chosen.dropLast(2)))
        assertEquals(listOf("", "", "", "", "，", "", "", "", "", "？"), sentenceOrderSeparators(task.sourceText, words))
    }

    @Test fun duplicateWordsAreInterchangeableInFullAndPartialTasks() {
        val repeated = listOf("我", "想", "想", "茶", "你")
        val task = makeSentenceOrderTask(repeated, "我", 1, emptyList(), random = Random(1))
        val duplicateTask = task.copy(missingIndices = setOf(0, 1, 2), tokens = task.correctTokens.take(3))
        assertTrue(duplicateTask.isCorrect(listOf("0|我", "2|想", "1|想")))
        assertFalse(duplicateTask.isCorrect(listOf("0|我", "1|想", "1|想")))
        assertEquals(setOf("我", "想"), duplicateTask.missingWords)
    }

    @Test fun distractorsNeverIncludeSentenceWordsOrDuplicateCandidates() {
        val task = task(100)
        val extras = task.tokens.filter { it.startsWith("x") }.map { it.substringAfter('|') }
        assertEquals(5, extras.size)
        assertEquals(extras.distinct(), extras)
        assertTrue(extras.none { it in words })
        assertFalse(task.isCorrect(solution(task).dropLast(1) + task.tokens.first { it.startsWith("x") }))
    }

    @Test fun targetGapIsRandomisedButAlwaysIncludedAndTemplateIsStable() {
        val positions = mutableSetOf<Set<Int>>()
        repeat(30) { seed ->
            val task = makeSentenceOrderTask(words, "想", 0, emptyList(), random = Random(seed))
            assertTrue(task.missingIndices.any { words[it] == "想" })
            assertEquals(task.template(emptyList()), task.template(emptyList()))
            positions += task.missingIndices
        }
        assertTrue(positions.size > 1)
    }

    @Test fun defaultStepAndErrorsClampAndRemoveDistractorsBeforeGaps() {
        val level = sentenceOrderLevelAfterAnswer(3, 9, false)
        assertEquals(1, level)
        assertEquals(4, task(level).answerSize)
        assertEquals(0, sentenceOrderLevelAfterAnswer(0, 9, false))
        assertEquals(0, sentenceOrderLevelAfterAnswer(1, 9, false))
        assertEquals(11, sentenceOrderLevelAfterAnswer(100, 9, true))
        assertEquals(9, sentenceOrderLevelAfterAnswer(100, 9, false))
        assertEquals(3, task(9).tokens.size - task(9).answerSize)
        assertEquals(5, sentenceOrderLevelAfterAnswer(5, 2, true))
    }

    @Test fun successesAccelerateGapsButAlwaysStopAtFullAssemblyBeforeDistractors() {
        val sentence = (1..12).map { "слово$it" }
        var level = 0
        val gaps = mutableListOf(3)
        for (streak in 1..4) {
            level = sentenceOrderLevelAfterAnswer(level, sentence.size, true, streak)
            val next = makeSentenceOrderTask(sentence, sentence.first(), level, listOf("лишнее"), random = Random(0))
            gaps += next.answerSize
            assertFalse(next.hasDistractors)
        }
        assertEquals(listOf(3, 4, 6, 9, 12), gaps)
        val afterFullSuccess = sentenceOrderLevelAfterAnswer(level, sentence.size, true, 5)
        val withExtra = makeSentenceOrderTask(sentence, sentence.first(), afterFullSuccess, listOf("лишнее"), random = Random(0))
        assertEquals(12, withExtra.answerSize)
        assertEquals(1, withExtra.tokens.size - withExtra.answerSize)
        assertEquals(9, sentenceOrderLevelAfterAnswer(8, 12, true, Int.MAX_VALUE))
        assertEquals(2, sentenceOrderLevelAfterAnswer(1, 5, true, 100))
        assertEquals(1, sentenceOrderLevelAfterAnswer(0, 2, true, 100))
        assertEquals(14, sentenceOrderLevelAfterAnswer(14, 12, true, 100))
    }

    @Test fun errorRemovesTwoGapsAndNextSuccessfulStreakStartsAtOne() {
        for ((before, after) in listOf(3 to 3, 4 to 3, 6 to 4, 9 to 7)) {
            val easier = sentenceOrderLevelAfterAnswer(before - 3, 12, false, 100)
            assertEquals(after, easier + 3)
            val next = sentenceOrderLevelAfterAnswer(easier, 12, true, 1)
            assertEquals(after + 1, next + 3)
        }
        var level = sentenceOrderLevelAfterAnswer(3, 12, false)
        assertEquals(4, level + 3)
        level = sentenceOrderLevelAfterAnswer(level, 12, true, 1)
        assertEquals(5, level + 3)
        level = sentenceOrderLevelAfterAnswer(level, 12, true, 2)
        assertEquals(7, level + 3)
    }

    @Test fun newPhraseQueueCountsUniquePhrasesAndOnlyFullAssemblyCompletesThem() {
        var queue = listOf(1L, 2L, 3L)
        queue = advanceNewPhraseQueue(queue, true, false) { it }
        assertEquals(listOf(2L, 3L, 1L), queue)
        queue = advanceNewPhraseQueue(queue, false, true) { it }
        assertEquals(listOf(2L, 3L, 1L), queue)
        queue = advanceNewPhraseQueue(queue, false, false) { it }
        assertEquals(3, queue.distinct().size)
        queue = advanceNewPhraseQueue(queue, true, false) { it }
        assertEquals(listOf(3L, 1L, 2L), queue)
        queue = advanceNewPhraseQueue(queue, true, true) { it }
        assertEquals(listOf(1L, 2L), queue)
        assertEquals(emptyList<Long>(), advanceNewPhraseQueue(listOf(1L, 1L), true, true) { it })
    }

    @Test fun successfulCorrectionSkipsMatchingButEveryFailureKeepsIt() {
        assertTrue(shouldMatchAfterSentence(true, false))
        assertTrue(shouldMatchAfterSentence(false, false))
        assertTrue(shouldMatchAfterSentence(false, true))
        assertFalse(shouldMatchAfterSentence(true, true))
    }

    @Test fun currentCardCanBeSeparatedFromALongerKnownWord() {
        val vocabulary = PhraseVocabulary(listOf("我", "想", "喝", "茶", "喝茶"))
        assertEquals(listOf("我", "想", "喝茶"), vocabulary.words("我想喝茶。"))
        assertEquals(listOf("我", "想", "喝", "茶"), vocabulary.wordsContaining("我想喝茶。", "茶"))
        assertEquals(listOf("我", "想", "喝", "茶"), vocabulary.wordsContaining("我想喝茶。", "茶"))
        assertNull(PhraseVocabulary(listOf("我", "喝茶", "茶")).wordsContaining("我喝茶。", "茶"))
    }

    @Test fun preparedFragmentsAreSplitIntoWordsWithoutMergingExplicitWordBoundaries() {
        val vocabulary = PhraseVocabulary(listOf("我", "想", "喝", "茶", "你", "好", "你好"))
        assertEquals(listOf("我", "想", "喝", "茶", "你", "好"),
            vocabulary.wordsWithBoundaries("我想喝茶你好。", listOf("我想", "喝茶", "你", "好")))
        assertNull(vocabulary.wordsWithBoundaries("我想喝茶你好。", listOf("我", "想")))
        assertNull(vocabulary.wordsWithBoundaries("我想喝茶。", listOf("我", "", "想喝茶")))
    }
}
