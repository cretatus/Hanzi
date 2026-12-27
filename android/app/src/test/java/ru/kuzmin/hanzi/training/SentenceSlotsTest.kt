package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class SentenceSlotsTest {
    @Test fun checkRequiresTheCurrentEditablePositionsNotOnlyTheWordCount() {
        val task=SentenceOrderTask(listOf("我","的","茶","的"),setOf(0,2,3),
            listOf("0|我","2|茶","3|的","x0|你"),"我的茶的")
        assertFalse(SentenceSlots(mapOf(0 to "0|我",1 to "2|茶",3 to "3|的")).isComplete(task))
        assertFalse(SentenceSlots(mapOf(0 to "0|我",2 to "2|茶")).isComplete(task))
        assertFalse(SentenceSlots(mapOf(0 to "0|我",2 to "2|茶",3 to "old|的")).isComplete(task))
        assertFalse(SentenceSlots(mapOf(0 to "0|我",2 to "0|我",3 to "3|的")).isComplete(task))
        assertTrue(SentenceSlots(mapOf(0 to "0|我",2 to "2|茶",3 to "3|的")).isComplete(task))
        // A valid distractor may fill a slot: completeness does not pre-judge correctness.
        assertTrue(SentenceSlots(mapOf(0 to "0|我",2 to "x0|你",3 to "3|的")).isComplete(task))
    }

    @Test fun swipeMovesTheWholeGroupIntoTheNearestGapAndUndoFollowsTheWord() {
        val task=SentenceOrderTask((0..6).map { "слово$it" },(0..6).toSet(),(0..6).map { "$it|слово$it" },"")
        val initial=SentenceSlots(mapOf(0 to "0|слово0",2 to "2|слово2",3 to "3|слово3",4 to "4|слово4",6 to "6|слово6"),listOf(0,2,4,6,3))
        val left=initial.shift(3,-1,task)
        assertEquals(mapOf(0 to "0|слово0",1 to "2|слово2",2 to "3|слово3",4 to "4|слово4",6 to "6|слово6"),left.placed)
        assertEquals(3,left.active)
        assertFalse(2 in left.undo().placed)
        val right=initial.shift(3,1,task)
        assertEquals("3|слово3",right.placed[4]);assertEquals("4|слово4",right.placed[5]);assertFalse(3 in right.placed)
        assertEquals(initial.placed.values.toSet(),right.placed.values.toSet())
    }
    @Test fun swipeKeepsFixedWordsAndDoesNothingWithoutAGap() {
        val task=SentenceOrderTask(listOf("我","想","喝","茶"),setOf(0,2,3),listOf("0|我","2|喝","3|茶"),"我想喝茶。")
        val initial=SentenceSlots(mapOf(2 to "2|喝",3 to "3|茶"),listOf(2,3))
        val shifted=initial.shift(3,-1,task)
        assertEquals(mapOf(0 to "2|喝",2 to "3|茶"),shifted.placed)
        assertFalse(1 in shifted.placed)
        assertEquals(initial,initial.shift(3,1,task))
        assertEquals(initial,initial.shift(0,-1,task))
    }
    private val task = SentenceOrderTask(listOf("我", "想", "喝", "茶"), setOf(0, 1, 2, 3),
        listOf("0|我", "1|想", "2|喝", "3|茶"), "我想喝茶。")
    @Test fun returnedTokensGoToEndInReturnOrderIncludingUndoAndRepeatedReturns() {
        var state = SentenceSlots().insert("0|我", task).insert("1|想", task)
        assertEquals(listOf("2|喝", "3|茶"), state.availableTokens(task.tokens))
        state = state.select(0, task).undo()
        assertEquals(listOf("2|喝", "3|茶", "0|我", "1|想"), state.availableTokens(task.tokens))
        state = state.insert("0|我", task).undo()
        assertEquals(listOf("2|喝", "3|茶", "1|想", "0|我"), state.availableTokens(task.tokens))
    }
    @Test fun returningRepeatedCharactersAndDistractorsPreservesDistinctTokenIds() {
        val repeated = SentenceOrderTask(listOf("看", "看"), setOf(0, 1),
            listOf("0|看", "1|看", "x0|见"), "看看")
        val state = SentenceSlots().insert("0|看", repeated).insert("x0|见", repeated)
            .select(0, repeated).select(1, repeated)
        assertEquals(listOf("1|看", "0|看", "x0|见"), state.availableTokens(repeated.tokens))
    }
    @Test fun outOfOrderPlacementAndUndoFollowInsertionNotSentenceOrder() {
        var state = SentenceSlots().select(3, task).insert("3|茶", task)
        assertNull(state.active)
        state = state.insert("0|我", task)
        assertEquals(1, state.active)
        state = state.insert("1|想", task).insert("2|喝", task)
        assertTrue(task.isCorrect(state.chosen))
        state = state.undo()
        assertEquals(setOf(0, 1, 3), state.placed.keys)
        state = state.undo().undo().undo()
        assertTrue(state.placed.isEmpty())
    }
    @Test fun filledSlotReturnsItsTokenAndEmptySlotTogglesSelection() {
        var state = SentenceSlots().insert("0|我", task)
        state = state.select(0, task)
        assertTrue(state.chosen.isEmpty())
        assertEquals(0, state.active)
        state = state.select(0, task)
        assertNull(state.active)
        state = state.select(2, task).insert("2|喝", task)
        assertEquals(3, state.active)
        assertEquals(state, state.insert("2|喝", task))
        assertEquals(state, state.insert("invented", task))
    }
}
