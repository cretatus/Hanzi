package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard

class StudySelectionTest {
    @Test fun similarityPrefersSameLengthCommonCharactersAndDoesNotInventCards() {
        val target=HanziCard(1,"头脑","tóunǎo","мозг")
        val pool=listOf(HanziCard(2,"街头","jiētóu","улица"),HanziCard(3,"点头","diǎntóu","кивать"),
            HanziCard(4,"头","tóu","голова"),HanziCard(5,"学校","xuéxiào","школа"))
        val chosen=similarWords(target,pool,2)
        assertEquals(setOf(2L,3L),chosen.map { it.id }.toSet())
    }
    @Test fun pinyinAllowsToneContrastsButRejectsExactHomophones() {
        val target=HanziCard(1,"常","cháng","часто")
        val pool=listOf(HanziCard(2,"唱","chàng","петь"),HanziCard(3,"长","cháng","длинный"),HanziCard(4,"茶","chá","чай"))
        assertEquals(2L,similarWords(target,pool,1,true).single().id)
        assertFalse(similarWords(target,pool,7,true).any { it.id==3L })
    }
    @Test fun grammarCandidatesAreNotConfirmedTagsAndExistingTextSurvivesTagging() {
        assertTrue(suggestedGrammar("因为下雨，所以不去。").any { it.id=="yinwei_suoyi" })
        assertTrue(grammarTags("因为…所以…").isEmpty())
        val text=withGrammarTags("Сложное предложение",listOf("yinwei_suoyi","unknown"))
        assertEquals(setOf("yinwei_suoyi"),grammarTags(text))
        assertTrue(text.startsWith("Сложное предложение"))
        assertEquals(text,withGrammarTags(text,listOf("yinwei_suoyi")))
    }
}
