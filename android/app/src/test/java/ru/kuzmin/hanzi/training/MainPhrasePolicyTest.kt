package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.DictionaryPhrase

class MainPhrasePolicyTest {
    @Test fun appliesTheSettingToTheCurrentCardEvenWhenPhrasesAreShared() {
        val bundled = DictionaryPhrase(1, 10, "a", 1, "你好", "", "Привет", "")
        val user = DictionaryPhrase(2, 20, "b", 1, "你好", "", "Привет", "",
            linkedCardIds = listOf(1, 2))
        val phrases = listOf(bundled, user)
        fun select(card: Long, enabled: Boolean, local: Boolean = false) =
            filterMainTrainingPhrases(phrases, card, local, enabled, setOf(2L), setOf(10L))
        assertEquals(listOf(bundled), select(1, false))
        assertEquals(phrases, select(1, true))
        assertEquals(phrases, select(2, false))
        assertEquals(phrases, select(1, false, local = true))
    }
}
