package ru.kuzmin.hanzi

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PhraseImportUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun userCanCopyPromptPastePreparedPhrasesAndImport() {
        val name = "Phrase UI ${System.nanoTime()}"
        rule.onNodeWithTag("home.createDictionary").performClick()
        rule.onNodeWithTag("dialog.set.name").performTextInput(name)
        rule.onNodeWithTag("dialog.set.create").performClick()
        rule.onNodeWithTag("set.importPhrases").performScrollTo().performClick()
        rule.onNodeWithTag("dialog.importPhrases.prompt").performClick()
        rule.runOnIdle {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val prompt = clipboard.primaryClip!!.getItemAt(0).text.toString()
            assertTrue(prompt.contains("orderingTokens"))
            assertTrue(prompt.contains("\"translation\":\"чай\""))
        }
        rule.onNodeWithTag("dialog.importPhrases.text").performTextInput("""
            {"version":1,"phrases":[{"content":"我喝澜星雾茶。","translation":"Я пью чай Ланьсинъу.",
            "words":[{"hanzi":"我","pinyin":"wǒ","translation":"я"},{"hanzi":"喝","pinyin":"hē","translation":"пить"},
            {"hanzi":"澜星雾茶","pinyin":"lán xīng wù chá","translation":"чай Ланьсинъу"}]}]}
        """.trimIndent())
        rule.waitUntil(60_000) {
            rule.onAllNodesWithText("Готово к импорту: 1 из 1 фраз.").fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Ready to import: 1 of 1 phrases.").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("dialog.importPhrases.import").assertIsEnabled().performClick()
        rule.waitUntil(60_000) { rule.onAllNodesWithTag("dialog.importPhrases.result").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("dialog.importPhrases.close").performClick()
        rule.onNodeWithTag("set.phrases").performScrollTo().performClick()
        rule.onNodeWithText("我喝澜星雾茶。").assertIsDisplayed()
    }
}
