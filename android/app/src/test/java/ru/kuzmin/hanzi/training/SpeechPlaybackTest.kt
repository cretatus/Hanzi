package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.WritingPromptSource

class SpeechPlaybackTest {
    @Test fun pinyinRecognitionUsesSpokenPromptsAlongsideExistingAudioAndWriting() {
        val spoken = setOf(ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION,
            ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION)
        ExerciseType.entries.forEach { type -> assertEquals(type.name, type in spoken, type.hasSpokenPrompt()) }
        assertTrue(ExerciseType.PINYIN_TO_HANZI.isSpokenPinyinPrompt())
        assertTrue(ExerciseType.PINYIN_TO_TRANSLATION.isSpokenPinyinPrompt())
        assertFalse(ExerciseType.HANZI_TO_PINYIN.isSpokenPinyinPrompt())
        assertFalse(ExerciseType.TRANSLATION_TO_PINYIN.isSpokenPinyinPrompt())
        assertTrue(ExerciseType.WRITE_HANZI.hasSpokenPrompt(WritingPromptSource.AUDIO))
        assertFalse(ExerciseType.WRITE_HANZI.hasSpokenPrompt(WritingPromptSource.PINYIN))
    }
    @Test fun warmupIsAlwaysTwoSilentSyllablesRegardlessOfPhraseLength() {
        val longText = "这是一个很长的句子。".repeat(40)
        val plan = speechPlaybackPlan(longText, true)
        assertEquals(2, plan.size)
        assertEquals(SpeechPart("啊啊", 0f, true, true), plan.first())
        assertEquals(SpeechPart(longText, 1f, false), plan.last())
        assertEquals(plan.first(), speechPlaybackPlan("好", true).first())
    }

    @Test fun disabledWarmupSpeaksTheRequestedTextDirectlyAtFullVolume() {
        assertEquals(listOf(SpeechPart("你好", 1f, true)), speechPlaybackPlan("你好", false))
    }

    @Test fun blankTextNeverQueuesWarmupAlone() {
        assertTrue(speechPlaybackPlan(" ", true).isEmpty())
        assertTrue(speechPlaybackPlan("", false).isEmpty())
    }
}
