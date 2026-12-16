package ru.kuzmin.hanzi

import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase

class HomeScrollInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun onlyDictionaryListScrollsAndPositionSurvivesNavigationAndRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val database = HanziDatabase(instrumentation.targetContext)
        val sets = List(12) { database.createSet("Scroll test ${System.nanoTime()} $it", "") }
        try {
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            val primaryTag = if (rule.onAllNodesWithTag("home.continue").fetchSemanticsNodes().isEmpty()) "home.start" else "home.continue"
            val headerButtons = listOf(primaryTag, "home.review", "home.learningMode", "home.language")
                .map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
            headerButtons.zipWithNext().forEach { (left, right) ->
                assertEquals(left.center.y, right.center.y, 1f)
                assertTrue(left.right <= right.left)
            }
            rule.onNodeWithTag("home.createDictionary").assertIsDisplayed()
            val headingBounds = rule.onNodeWithTag("home.dictionariesHeading").fetchSemanticsNode().boundsInRoot
            val controlsBounds = rule.onNodeWithTag("home.learningMode").fetchSemanticsNode().boundsInRoot
            val lastTile = "dictionary.tile.${sets.last()}"
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag(lastTile))
            rule.onNodeWithTag(lastTile).assertIsDisplayed()
            assertEquals(headingBounds, rule.onNodeWithTag("home.dictionariesHeading").fetchSemanticsNode().boundsInRoot)
            assertEquals(controlsBounds, rule.onNodeWithTag("home.learningMode").fetchSemanticsNode().boundsInRoot)
            fun position() = rule.onNodeWithTag("home.list").fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value()
            val scrolledPosition = position()
            val tileBefore = rule.onNodeWithTag(lastTile).fetchSemanticsNode().boundsInRoot
            val listBefore = rule.onNodeWithTag("home.list").fetchSemanticsNode().boundsInRoot
            assertTrue(scrolledPosition > 0f)
            rule.onNodeWithTag(lastTile).performClick()
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithTag(lastTile).assertIsDisplayed()
            assertEquals(scrolledPosition, position(), 0.01f)
            assertEquals(tileBefore.top, rule.onNodeWithTag(lastTile).fetchSemanticsNode().boundsInRoot.top, 1f)
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            rule.onNodeWithTag(lastTile).assertIsDisplayed()
            assertEquals("tileBefore=$tileBefore tileAfter=${rule.onNodeWithTag(lastTile).fetchSemanticsNode().boundsInRoot}; listBefore=$listBefore listAfter=${rule.onNodeWithTag("home.list").fetchSemanticsNode().boundsInRoot}; headingBefore=$headingBounds headingAfter=${rule.onNodeWithTag("home.dictionariesHeading").fetchSemanticsNode().boundsInRoot}", scrolledPosition, position(), 0.01f)
            assertEquals(tileBefore.top, rule.onNodeWithTag(lastTile).fetchSemanticsNode().boundsInRoot.top, 1f)
            // Shell-owned test artifact survives removal of the isolated test app.
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
                "screencap -p /data/local/tmp/hanzi-home-list.png",
            )).use { it.readBytes() }
        } finally {
            sets.forEach(database::deleteSet)
            database.close()
        }
    }
}
