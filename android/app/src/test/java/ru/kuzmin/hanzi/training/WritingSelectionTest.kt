package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.WritingProgress

class WritingSelectionTest {
    @Test fun guidedWritingAfterErrorTargetsFailedGlyphNotFirstInWord() {
        val available = setOf("网", "贷", "公")
        assertEquals("贷", guidedWritingCharacter("网贷", "贷", null, available))
        assertEquals("贷", guidedWritingCharacter("网贷", "贷", "网", available))
        assertEquals("网", guidedWritingCharacter("网贷", null, null, available))
        assertEquals("网", guidedWritingCharacter("网贷", "贷", null, setOf("网")))
        assertEquals(null, guidedWritingCharacter("网贷", "贷", null, emptySet()))
    }
    @Test fun guidedWritingCyclesInWordOrderRegardlessOfOtherPractice() {
        val available = setOf("学", "习", "者")
        val word = "学习者"
        assertEquals("学", nextGuidedWritingCharacter(word, available, null))
        assertEquals("习", nextGuidedWritingCharacter(word, available, "学"))
        assertEquals("者", nextGuidedWritingCharacter(word, available, "习"))
        assertEquals("学", nextGuidedWritingCharacter(word, available, "者"))
        assertEquals("习", nextGuidedWritingCharacter(word, available - "者", "学"))
        assertEquals("学", nextGuidedWritingCharacter(word, available - "者", "者"))
        assertEquals("看", nextGuidedWritingCharacter("看看", setOf("看"), "看"))
        assertEquals(null, nextGuidedWritingCharacter(word, emptySet(), null))
    }
    @Test fun firstLearningPracticeUsesWordOrderAndAvailableUniqueCharacters() {
        assertEquals(listOf("看", "书"), firstLearningWritingCharacters("看看书2", setOf("书", "看", "人")))
        assertEquals(listOf("书"), firstLearningWritingCharacters("看书", setOf("书")))
        assertEquals(emptyList<String>(), firstLearningWritingCharacters("看书", emptySet()))
    }
    @Test fun largestUnlearnedGapTakesPriorityOverAge() {
        val progress = mapOf("木" to WritingProgress(4, 0), "林" to WritingProgress(2, 100))
        assertEquals("林", selectWritingCharacter(listOf("林", "木"), progress::getValue) { 8 })
    }
    @Test fun tiesUseOldestAttemptIncludingNeverDrawnCharacters() {
        val progress = mapOf("木" to WritingProgress(1, 100), "林" to WritingProgress(1, 0))
        assertEquals("林", selectWritingCharacter(listOf("木", "林"), progress::getValue) { 8 })
        assertEquals("木", selectWritingCharacter(listOf("木", "林"), { WritingProgress(2, 100) }) { 8 })
    }
    @Test fun repeatsAreOneCandidateAndLevelsAreLimitedByTheActualStrokeCount() {
        val progress = mapOf("木" to WritingProgress(20), "林" to WritingProgress(5))
        val reads = mutableListOf<String>()
        assertEquals("林", selectWritingCharacter(listOf("木", "木", "林"), {
            reads += it; progress.getValue(it)
        }) { if (it == "木") 4 else 8 })
        assertEquals(listOf("木", "林"), reads)
    }
    @Test fun fullyPractisedFirstCharacterDoesNotStarveTheRestOfTheWord() {
        val levels = mutableMapOf("什" to WritingProgress(8, 0), "么" to WritingProgress(1, 0), "的" to WritingProgress(1, 0))
        val totals = mapOf("什" to 8, "么" to 3, "的" to 8)
        assertEquals("的", selectWritingCharacter(totals.keys.toList(), levels::getValue, totals::getValue))
        levels["的"] = WritingProgress(7, 100)
        assertEquals("么", selectWritingCharacter(totals.keys.toList(), levels::getValue, totals::getValue))
    }
    @Test fun allFullyPractisedCharactersRotateByLastPractice() {
        val levels = mapOf("什" to WritingProgress(8, 200), "么" to WritingProgress(3, 100))
        assertEquals("么", selectWritingCharacter(levels.keys.toList(), levels::getValue) { if (it == "什") 8 else 3 })
    }
}
