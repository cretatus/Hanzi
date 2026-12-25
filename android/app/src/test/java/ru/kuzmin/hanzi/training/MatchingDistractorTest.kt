package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard
import kotlin.random.Random

class MatchingDistractorTest {
    private val cards = (1L..22L).map { HanziCard(it, (0x4e00+it.toInt()).toChar().toString(),"p$it","meaning$it") }
    @Test fun sixTargetsAndTwoUnmatchedRows() {
        var board=makeWordMatchingBoard(cards.take(6),Random(1)).withDistractors(cards,2,Random(2))
        assertTrue(board.valid())
        assertEquals(8,board.leftOrder.size)
        assertEquals(8,board.rightOrder.size)
        assertEquals(cards.take(6).map { it.id }.toSet(),board.leftOrder.toSet().intersect(board.rightOrder.toSet()))
        val left=board.leftOrder.first { it !in board.wordOrder }
        val right=board.rightOrder.first { it !in board.wordOrder }
        board=board.answerWithBalance(left,right,mapOf(left to 4,right to 3))
        assertEquals(-7,board.balance)
        assertFalse(board.complete)
        board=board.answerWithBalance(1,right,mapOf(1L to 3,right to 0))
        assertEquals(-10,board.balance)
        for(id in 1L..6L) board=board.answerWithBalance(id,id,emptyMap())
        assertTrue(board.complete)
        assertFalse(board.accepts(left,right))
        assertEquals(-4,board.balance)
        assertTrue(board.remap { it+100 }!!.valid())
    }
    @Test fun sevenDistractorsStillHaveExactlyEightRows() {
        val board=makeWordMatchingBoard(cards.take(1),Random(1)).withDistractors(cards,7,Random(2))
        assertEquals(8,board.leftOrder.size)
        assertEquals(8,board.rightOrder.size)
        assertEquals(7,board.distractorCount)
        assertTrue(board.answer(1,1).complete)
        assertTrue(board.valid())
    }
    @Test fun eachSettingHasExactlyEightRows() {
        for (d in 1..7) {
            val targets=matchingTargetPairCount(d)
            val board=makeWordMatchingBoard(cards.take(targets),Random(d)).withDistractors(cards,d,Random(d+1))
            assertEquals(8,board.leftOrder.size)
            assertEquals(8,board.rightOrder.size)
            assertEquals(targets,board.wordOrder.size)
            assertEquals(d,board.distractorCount)
            assertTrue(board.valid())
        }
        val words=cards.take(10)
        val planned=balancedPhraseMatchingCards(words,cards.drop(10),Random(1),pairCount=6)
        assertEquals(12,planned.size)
        assertTrue(planned.map { it.id }.containsAll(words.map { it.id }))
    }
    @Test fun ambiguousTranslationsAreExcludedAndPoolMayBeSmall() {
        val first=cards.take(6)
        val duplicate=cards[6].copy(translation=first.first().translation)
        val board=makeWordMatchingBoard(first,Random(1)).withDistractors(first+duplicate+cards[9]+cards[10],7,Random(2))
        assertEquals(1,board.distractorCount)
        assertFalse(duplicate.id in board.displayIds)
    }
}
