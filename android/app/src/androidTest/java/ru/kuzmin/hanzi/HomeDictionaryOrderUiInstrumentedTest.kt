package ru.kuzmin.hanzi

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.getStudyOrder

class HomeDictionaryOrderUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun reorderAndEnableOnHomePersistWhileGeneralStaysLast() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val first = db.createSet("Order UI A ${System.nanoTime()}", "")
        val second = db.createSet("Order UI B ${System.nanoTime()}", "")
        try {
            val extra = db.getSets().single { it.name == "Extra" }.id
            rule.activityRule.scenario.recreate()
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.up.$second"))
            rule.onNodeWithTag("dictionary.up.$second").performClick()
            rule.runOnIdle { assertEquals(listOf(second, first), db.getStudyOrder().takeLast(2).map { it.setId }) }
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.enabled.$first"))
            rule.onNodeWithTag("dictionary.enabled.$first").performClick()
            rule.runOnIdle { assertFalse(db.getStudyOrder().single { it.setId == first }.enabled) }
            rule.activityRule.scenario.recreate()
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.tile.$extra"))
            rule.onNodeWithText("Общий").assertExists()
            rule.onNodeWithTag("dictionary.up.$extra").assertDoesNotExist()
            rule.onNodeWithTag("dictionary.down.$extra").assertDoesNotExist()
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.down.$first"))
            rule.onNodeWithTag("dictionary.down.$first").assertIsNotEnabled()
            rule.runOnIdle {
                assertEquals(listOf(second, first), db.getStudyOrder().takeLast(2).map { it.setId })
                assertFalse(db.getStudyOrder().single { it.setId == first }.enabled)
            }
        } finally {
            db.deleteSet(first)
            db.deleteSet(second)
            db.close()
        }
    }
}
