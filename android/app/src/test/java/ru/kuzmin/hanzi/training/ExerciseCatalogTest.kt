package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*
import ru.kuzmin.hanzi.data.HanziCard

class ExerciseCatalogTest {
    private val card = HanziCard(1,"你好","nǐ hǎo","hello")

    @Test fun structuralAndModeGatesRemainSeparate() {
        fun allowed(type: ru.kuzmin.hanzi.data.ExerciseType, audio: Boolean = false,
            contexts: List<ru.kuzmin.hanzi.data.ExerciseType> = emptyList(), grid: Boolean = false) =
            rotationBaseAvailable(type,card,listOf(card),audio,setOf("你"),contexts,grid)
        assertTrue(allowed(WRITE_HANZI))
        assertTrue(allowed(WORD_ASSEMBLY))
        assertFalse(allowed(AUDIO_TO_HANZI))
        assertTrue(allowed(AUDIO_TO_HANZI,audio=true))
        assertFalse(allowed(SENTENCE_ORDER))
        assertTrue(allowed(SENTENCE_ORDER,contexts=listOf(SENTENCE_ORDER)))
        assertFalse(allowed(HANZI_TO_TONE_GRID))
        assertTrue(allowed(HANZI_TO_TONE_GRID,grid=true))
        assertFalse(allowed(KEYBOARD_HANZI))
        assertFalse(allowed(WORD_MATCH))
    }

    @Test fun ambiguityAndCorrectionUseSharedDefinitions() {
        val sameReading = card.copy(id=2,hanzi="倪好",translation="other")
        assertFalse(isUnambiguousExercise(card,listOf(card,sameReading),PINYIN_TO_HANZI))
        assertTrue(isUnambiguousExercise(card,listOf(card,sameReading),TRANSLATION_TO_HANZI))
        assertEquals(HANZI_TO_PINYIN,correctionExercise(WORD_PINYIN_MATCH))
        assertEquals(TRANSLATION_TO_HANZI,correctionExercise(WORD_ASSEMBLY))
        assertEquals(ExerciseForm.SEQUENTIAL,SENTENCE_STEPS.descriptor.form)
    }
}
