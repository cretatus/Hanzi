package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseIdentityTest {
    @Test fun quotesPunctuationAndSpacesDoNotCreateAnotherPhrase() {
        val original = phraseContentKey("还来要钱？")
        for (text in listOf("“还来要钱？", "『还来要钱？』", "还 来\n要\t钱!", "还来要钱。", "  还来要钱？\u00a0")) {
            assertEquals(text, original, phraseContentKey(text))
        }
    }

    @Test fun lettersNumbersAndMeaningfulSymbolsArePreserved() {
        assertNotEquals(phraseContentKey("他有10元。"), phraseContentKey("他有20元。"))
        assertNotEquals(phraseContentKey("他有1.50元。"), phraseContentKey("他有150元。"))
        assertNotEquals(phraseContentKey("现在1:30。"), phraseContentKey("现在130。"))
        assertNotEquals(phraseContentKey("1—2"), phraseContentKey("12"))
        assertNotEquals(phraseContentKey("增加50%。"), phraseContentKey("增加50。"))
        assertNotEquals(phraseContentKey("他叫Alice。"), phraseContentKey("他叫Bob。"))
        assertNotEquals(phraseContentKey("1+2"), phraseContentKey("1=2"))
        assertEquals(phraseContentKey("lüè"), phraseContentKey("lu\u0308e\u0300"))
    }

    private fun phrase(id: Long, content: String, setId: Long = 10) = DictionaryPhrase(
        id = id, setId = setId, textKey = "test-$id", number = 1, content = content,
        pinyin = "", translation = "translation-$id", construction = "",
    )

    @Test fun representativesKeepTheirIdsMetadataAndInputOrderWithoutMergingRecords() {
        val first = phrase(1, "“还来要钱？")
        val duplicate = phrase(2, "还来要钱？")
        val other = phrase(3, "我喝茶。")
        val input = listOf(first, other, duplicate)
        assertEquals(listOf(first, other), uniquePhrasesByContent(input))
        assertEquals(3, input.size)
        assertEquals(first, uniquePhrasesByContent(input).first())
    }

    @Test fun ownDictionaryWinsOverSharedCorpusButForeignDictionaryIsNotInjected() {
        val bundled = phrase(1, "还来要钱？", 1)
        val own = phrase(2, "“还来要钱？", 10)
        val other = phrase(3, "我喝茶。", 1)
        assertEquals(listOf(own, other), uniquePhrasesByContent(listOf(bundled, other, own), preferredSetId = 10))
        assertEquals(listOf(bundled), uniquePhrasesByContent(listOf(bundled), preferredSetId = 20))
    }
}
