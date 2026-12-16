package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class SentenceSlotsTest {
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
