package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class SentenceSlotsTest {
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
