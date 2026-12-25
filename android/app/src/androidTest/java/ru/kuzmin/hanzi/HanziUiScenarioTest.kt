package ru.kuzmin.hanzi

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.fail
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end smoke checks, installed only as the separate `uiTest` app. */
@RunWith(AndroidJUnit4::class)
class HanziUiScenarioTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun homeScreenShowsDictionariesAndLanguageMenu() {
        nodeWithAnyText("Словари", "Dictionaries").assertIsDisplayed()
        nodeWithAnyText("HSK-1").assertIsDisplayed()
        composeRule.onNodeWithTag("home.language").performClick()
        nodeWithAnyText("🇬🇧 English").assertIsDisplayed()
    }

    @Test fun learningModeCanBeOpenedAndCancelled() {
        composeRule.onNodeWithTag("home.learningMode").performClick()
        nodeWithAnyText("Режим обучения", "Learning mode").assertIsDisplayed()
        composeRule.onNodeWithTag("mode.studyShare").assertExists()
        composeRule.onNodeWithTag("mode.cancel").performScrollTo().performClick()
        nodeWithAnyText("Словари", "Dictionaries").assertIsDisplayed()
    }

    @Test fun noviceCanStartTrainingAndContinueAfterVirtualTimeAdvance() {
        composeRule.runOnUiThread {
            composeRule.activity.useVirtualTimeForUiTest(0L)
            composeRule.activity.resetTrainingForUiTest()
        }

        composeRule.onNodeWithTag("home.learningMode").performClick()
        composeRule.onNodeWithTag("mode.apply").performScrollTo().performClick()
        composeRule.onNodeWithTag("home.continue").performClick()

        // A new learner sees a question. The Next button cannot be used until
        // an answer is selected; the dedicated semantic tag avoids guessing.
        composeRule.onNodeWithTag("training.next").assertIsNotEnabled()
        composeRule.onNodeWithTag("training.answer.correct").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("training.next").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("training.answer.correct").performScrollTo().assertIsDisplayed()

        // Advance two virtual days. No wall-clock wait or test-device clock
        // change is needed; the same UI remains usable after timers become due.
        composeRule.runOnUiThread {
            composeRule.activity.advanceVirtualTimeForUiTest(48L * 60 * 60 * 1000)
        }
        composeRule.runOnUiThread {
            assertEquals(48L * 60 * 60 * 1000, composeRule.activity.virtualNowForUiTest())
        }
        // The training screen remains responsive after virtual time elapses.
        composeRule.onNodeWithTag("training.answer.correct").performScrollTo().assertIsDisplayed()
    }

    @Test fun hskOneWritingScreenCanBeOpened() {
        nodeWithAnyText("HSK-1").performScrollTo().performClick()
        nodeWithAnyText("Письмо и черты", "Writing and strokes").performClick()
        nodeWithAnyText("Письмо и черты", "Writing and strokes").assertIsDisplayed()
        nodeWithAnyText("Следующий", "Next").performClick()
    }

    @Test fun customDictionaryCanAddCardOpenImportsAndBeDeleted() {
        val dictionaryName = "UI test ${System.currentTimeMillis()}"
        revealCreateDictionary().performClick()
        composeRule.onNodeWithTag("dialog.set.name").performTextInput(dictionaryName)
        composeRule.onNodeWithTag("dialog.set.description").performTextInput("Created by an isolated UI test")
        composeRule.onNodeWithTag("dialog.set.create").performClick()
        nodeWithAnyText(dictionaryName).assertIsDisplayed()

        composeRule.onNodeWithTag("set.addCard").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog.card.hanzi").performTextInput("测试")
        composeRule.onNodeWithTag("dialog.card.pinyin").performTextInput("cè")
        composeRule.onNodeWithTag("dialog.card.translation").performTextInput("тест")
        composeRule.onNodeWithTag("dialog.card.save").performClick()
        // Saving returns to the dictionary page; subsequent import controls
        // prove that the dialog was closed and the page remained usable.

        composeRule.onNodeWithTag("set.importList").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog.importList.cancel").performClick()
        composeRule.onNodeWithTag("set.importText").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog.importText.close").performClick()

        composeRule.onNodeWithTag("set.delete").performScrollTo().performClick()
        composeRule.onNodeWithTag("dialog.delete.confirm").performClick()
        nodeWithAnyText("Словари", "Dictionaries").assertIsDisplayed()
    }

    private fun nodeWithAnyText(vararg labels: String): SemanticsNodeInteraction {
        val label = labels.firstOrNull { text ->
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        } ?: run {
            fail("None of the labels are visible: ${labels.joinToString()}")
            error("unreachable")
        }
        return composeRule.onNodeWithText(label)
    }

    private fun revealCreateDictionary(): SemanticsNodeInteraction {
        repeat(4) {
            if (composeRule.onAllNodesWithTag("home.createDictionary").fetchSemanticsNodes().isNotEmpty()) {
                return composeRule.onNodeWithTag("home.createDictionary")
            }
            composeRule.onNodeWithTag("home.list").performTouchInput { swipeUp() }
        }
        return composeRule.onNodeWithTag("home.createDictionary")
    }
}
