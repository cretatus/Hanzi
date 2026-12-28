package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.keyboardWordEligible
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.MutableTrainingClock
import ru.kuzmin.hanzi.training.ScheduledCard

class KeyboardEligibilityInstrumentedTest {
    @Test fun firstLearningAloneUnlocksTypingAndReturningToLearningKeepsItUnlocked() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "keyboard-eligibility-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        val db = HanziDatabase(context, MutableTrainingClock(100))
        try {
            val set = db.createSet("Keyboard fixture", "")
            val id = db.addCard(set, "木头", "mùtou", "древесина", "")
            val learning = ScheduledCard(id, CardStatus.LEARNING, cycleCorrect=4, totalPresentations=4)
            db.saveScheduledCards(listOf(learning))
            assertFalse(db.keyboardWordEligible(id))
            db.saveScheduledCards(listOf(learning.copy(status=CardStatus.REVIEW_WAITING,
                nextReviewAt=2000, successfulReviewCycles=1, totalPresentations=5)))
            assertTrue(db.keyboardWordEligible(id)) // No history of the six translation types.
            db.saveScheduledCards(listOf(learning.copy(successfulReviewCycles=1, totalPresentations=6)))
            assertTrue(db.keyboardWordEligible(id))
        } finally { db.close(); directory.deleteRecursively() }
    }
}
