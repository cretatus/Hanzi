package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrammarPatternsTest {
    @Test fun extractsTags() {
        assertEquals(setOf("ba"), grammarTags("[grammar:ba] 把书放在桌子上"))
        assertEquals(setOf("yinwei_suoyi", "suiran_danshi"), grammarTags("[grammar:yinwei_suoyi] 因为 [grammar:suiran_danshi] 虽然"))
        assertEquals(emptySet<String>(), grammarTags("没有标记"))
    }

    @Test fun stripsTags() {
        assertEquals("把书放在桌子上", withoutGrammarTags("[grammar:ba] 把书放在桌子上"))
        assertEquals("把", withoutGrammarTags("[grammar:ba] 把"))
    }

    @Test fun addsOnlyValidUniqueTags() {
        assertEquals("把 [grammar:ba]", withGrammarTags("把", listOf("ba")))
        assertEquals("把 [grammar:ba]", withGrammarTags("把", listOf("ba", "ba")))
        assertEquals("把", withGrammarTags("把", listOf("no_such_tag")))
        assertEquals("[grammar:ba] 把", withGrammarTags("[grammar:ba] 把", listOf("ba")))
    }

    @Test fun suggestsByDetection() {
        assertTrue(suggestedGrammar("把书放在桌子上").any { it.id == "ba" })
        assertTrue(suggestedGrammar("没有").any { it.id == "meiyou" })
        assertTrue(suggestedGrammar("普通的句子").isEmpty())
    }
}
