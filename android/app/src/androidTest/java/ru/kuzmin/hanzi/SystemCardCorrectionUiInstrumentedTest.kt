package ru.kuzmin.hanzi

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.AppLanguage
import ru.kuzmin.hanzi.data.HanziDatabase

class SystemCardCorrectionUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun onlyLongPressInEitherDictionaryOpensSharedEditor() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val card = database.getCards(hsk.id).first()
            val privateSet = database.createSet("Protected shared UI ${System.nanoTime()}", "")
            database.linkExistingCard(privateSet, card.id)
            database.setApplicationLanguage(AppLanguage.RUSSIAN)
            val before = database.getScheduledCardsByIds(listOf(card.id))
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            fun openCards(setId: Long) {
                rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.tile.$setId"))
                rule.onNodeWithTag("dictionary.tile.$setId").performClick()
                rule.onNodeWithTag("set.cards").performScrollTo().performClick()
            }
            openCards(hsk.id)
            rule.onNodeWithTag("cards.search").performTextInput(card.hanzi)
            rule.onNodeWithTag("cards.card.${card.id}").performClick()
            rule.onNodeWithTag("dialog.card.save").assertDoesNotExist()
            rule.onNodeWithTag("cards.card.${card.id}").performTouchInput { longClick() }
            rule.onNodeWithTag("dialog.card.translation").performTextClearance()
            rule.onNodeWithTag("dialog.card.translation").performTextInput("Исправлено в системном словаре")
            rule.onNodeWithTag("dialog.card.save").performClick()
            rule.onNodeWithTag("dialog.card.save").assertDoesNotExist()
            assertEquals("Исправлено в системном словаре", database.getCards(privateSet).single().translation)
            assertEquals(before, database.getScheduledCardsByIds(listOf(card.id)))
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            openCards(privateSet)
            rule.onNodeWithTag("cards.card.${card.id}").performClick()
            rule.onNodeWithTag("dialog.card.save").assertDoesNotExist()
            rule.onNodeWithTag("cards.card.${card.id}").performTouchInput { longClick() }
            rule.onNodeWithTag("dialog.card.translation").performTextClearance()
            rule.onNodeWithTag("dialog.card.translation").performTextInput("Исправлено в пользовательском словаре")
            rule.onNodeWithTag("dialog.card.save").performClick()
            rule.onNodeWithTag("dialog.card.save").assertDoesNotExist()
            assertEquals("Исправлено в пользовательском словаре", database.getCards(privateSet).single().translation)
            assertEquals("Исправлено в пользовательском словаре", database.getCards(hsk.id).first { it.id == card.id }.translation)
            assertEquals(before, database.getScheduledCardsByIds(listOf(card.id)))
        } finally {
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }
}
