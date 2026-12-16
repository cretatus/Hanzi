package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

class MatchingVarietyTest {
    private val now=1_000_000_000L
    private val cards=listOf(HanziCard(1,"八","bā","восемь"),HanziCard(2,"九","jiǔ","девять"))

    @Test fun recentAndRepeatedCardsLoseWeightButRemainPossible() {
        val history=MatchingVariety()
        history.presented(listOf(1,1),now)
        assertEquals(0.02,history.weight(1,now),0.000001)
        val counts=IntArray(2); val random=Random(91)
        repeat(4000) { counts[variedMatchingCards(cards,{ history.weight(it.id,now) },random).first().id.toInt()-1]++ }
        assertTrue("Both must remain possible: ${counts.toList()}",counts.all { it>0 })
        assertTrue("Recent words should be rare: ${counts.toList()}",counts[0]<counts[1]/10)
        history.presented(listOf(1),now)
        assertTrue(history.weight(1,now)<0.02)
        assertTrue(history.weight(1,now+4L*86400000)>history.weight(1,now))
    }
    @Test fun longActualStreaksAreSoftlySuppressedAndAnErrorRemovesThePenalty() {
        val history=MatchingVariety()
        history.seed(emptyMap(),mapOf(1L to 50,2L to 10))
        assertTrue(history.weight(1,now)<history.weight(2,now)/10)
        val counts=IntArray(2);val random=Random(102)
        repeat(4000) { counts[variedMatchingCards(cards,{ history.weight(it.id,now) },random).first().id.toInt()-1]++ }
        assertTrue(counts[0]>0 && counts[0]<counts[1]/10)
        history.updateStreaks(mapOf(1L to 0))
        assertEquals(history.weight(2,now),history.weight(1,now),0.000001)
    }
    @Test fun persistentHistoryAlsoAppliesToANewSession() {
        val history=MatchingVariety()
        history.seed(mapOf(1L to now),emptyMap())
        assertTrue(history.weight(1,now)<history.weight(2,now))
        assertEquals(1.0,history.weight(1,now+4L*86400000),0.000001)
    }
    @Test fun similarityDoesNotForceTheSameCardAcrossDifferentAnchors() {
        val anchors=listOf(HanziCard(20,"头脑","tóunǎo","мозг"),HanziCard(21,"头部","tóubù","часть головы"))
        val pool=listOf(HanziCard(1,"街头","jiētóu","улица"),HanziCard(2,"点头","diǎntóu","кивок"),
            HanziCard(3,"头发","tóufa","волосы"),HanziCard(4,"学校","xuéxiào","школа"))
        val history=MatchingVariety();history.presented(listOf(1),now)
        val random=Random(321);var repeats=0;var others=0
        repeat(1200) { iteration ->
            val chosen=similarWords(anchors[iteration%2],pool,1,random=random,matchingWeight={ history.weight(it.id,now) }).single()
            if(chosen.id==1L) repeats++ else others++
        }
        assertTrue(repeats>0)
        assertTrue("Diversity wins over strict similarity: $repeats/$others",repeats<others/5)
    }
    @Test fun scarcePoolStillUsesWellLearnedWordsAndKeepsAllRequiredPhraseWords() {
        val history=MatchingVariety();history.seed(emptyMap(),mapOf(1L to 1000))
        history.presented(listOf(1),now)
        val ordered=variedMatchingCards(cards,{ history.weight(it.id,now) },Random(1))
        assertEquals(cards.map { it.id }.toSet(),ordered.map { it.id }.toSet())
        val required=listOf(cards.first())
        assertTrue(phraseMatchingCandidates(required,ordered).any { it.id==1L })
        val anchor=HanziCard(3,"十","shí","десять")
        assertEquals(setOf(1L,2L),similarWords(anchor,cards,7,matchingWeight={ history.weight(it.id,now) }).map { it.id }.toSet())
    }
}
