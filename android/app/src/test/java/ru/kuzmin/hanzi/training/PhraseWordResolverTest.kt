package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.kuzmin.hanzi.data.DictionaryPhrase
import ru.kuzmin.hanzi.data.HanziCard

class PhraseWordResolverTest {
    private fun card(id: Long, hanzi: String) = HanziCard(id, hanzi, "p$id", "перевод$id")
    private fun phrase(linkedCardIds: List<Long>, content: String = "喝茶") = DictionaryPhrase(
        id = 1, setId = 1, textKey = "t", number = 1, content = content, pinyin = "", translation = "",
        construction = "", linkedCardIds = linkedCardIds,
    )

    @Test fun linkedCardWinsOverKnownCardForSameWord() {
        val known = listOf(card(1, "喝"), card(2, "茶"))
        val linked = listOf(card(1, "喝"), card(3, "茶"))
        val resolver = PhraseWordResolver(PhraseVocabulary(listOf("喝", "茶")), known, linked, emptySet())
        assertEquals(listOf(1L, 3L), resolver.wordIds(phrase(listOf(1, 3)), listOf("喝", "茶")))
    }

    @Test fun knownCardIsUsedWhenWordHasNoLinkedCard() {
        val known = listOf(card(1, "喝"), card(2, "茶"))
        val resolver = PhraseWordResolver(PhraseVocabulary(listOf("喝", "茶")), known, emptyList(), emptySet())
        assertEquals(listOf(1L, 2L), resolver.wordIds(phrase(listOf(1)), listOf("喝", "茶")))
    }

    @Test fun learnedRepresentativeWinsForDuplicateWord() {
        val known = listOf(card(1, "茶"), card(2, "茶"))
        val resolver = PhraseWordResolver(PhraseVocabulary(listOf("茶")), known, emptyList(), setOf(1L))
        assertEquals(listOf(1L), resolver.wordIds(phrase(emptyList(), content = "茶茶"), listOf("茶", "茶")))
    }

    @Test fun missingWordReturnsNull() {
        val known = listOf(card(1, "喝"))
        val resolver = PhraseWordResolver(PhraseVocabulary(listOf("喝")), known, emptyList(), emptySet())
        assertNull(resolver.wordIds(phrase(emptyList(), content = "喝茶"), listOf("喝", "茶")))
    }
}
