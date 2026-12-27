package ru.kuzmin.hanzi

import android.content.ContextWrapper
import android.content.ClipboardManager
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class TrainingEditorUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun gearEditsSystemWordAndPhraseWithoutChangingProgress() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "training-editor-${System.nanoTime()}").apply { mkdirs() }
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        })
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            val set = db.createSet("Training editor", "")
            val system = db.getTextImportCards().first { it.hanzi == "我" && it.isSystem }
            db.linkExistingCard(set, system.id)
            val custom = db.addCard(set, "龘龘", "dá", "дракон", "")
            val ids = listOf(system.id, custom)
            db.saveScheduledCards(ids.map { ScheduledCard(it, CardStatus.LEARNING, cycleCorrect = 2) })
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "test", number = 1,
                content = "我龘龘。", pinyin = "wǒ dá", translation = "Старый перевод фразы", construction = ""), ids)
            db.recordSentenceOrderAnswer(phrase, true, false, 2, 0)
            val before = db.getScheduledCardsByIds(ids)
            val beforePhrase = db.getSentenceOrderLevels()
            val templates = AiPromptTemplates("Объясни:\n{expressions}", "Проверь:\n{expressions}")
            db.saveTrainingSettings(TrainingSettings(6, 20, aiPromptTemplates = templates))
            assertEquals(templates, db.getTrainingSettings()?.aiPromptTemplates)
            fun copied(): String {
                var text = ""
                rule.runOnIdle { text = target.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
                return text
            }
            fun mount(mode: LocalTrainingMode) {
                val cards = db.getCards(set)
                val states = db.getLocalScheduledTrainingCards(set)
                val pool = db.getPhraseTrainingPhrases(set, "ru", true)
                val vocabulary = PhraseVocabulary(db.getKnownPhraseCards(7, emptySet()).map { it.hanzi })
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Surface {
                    Training(cards, states, 7, set, if (mode == LocalTrainingMode.WORDS) null else set,
                        "Training editor", mode, true, pool, vocabulary, SchedulerConfig(), 3,
                        false, "ru", db, SystemTrainingClock, {}, {})
                } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.manage").fetchSemanticsNodes().isNotEmpty() }
            }
            fun edit() {
                rule.onNodeWithTag("training.manage").performClick()
                rule.onNodeWithTag("training.edit").performClick()
            }
            db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION, listOf(system.id), 0))
            mount(LocalTrainingMode.WORDS)
            rule.onNodeWithTag("training.ai").assertDoesNotExist()
            rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
            rule.onNodeWithTag("training.ai").performClick()
            rule.onNodeWithTag("training.ai.explain").performClick()
            assertTrue(copied().startsWith("Объясни:\n\"我\";"))
            edit()
            rule.onNodeWithTag("dialog.card.translation").performScrollTo().performTextReplacement("Исправленный перевод слова")
            rule.onNodeWithTag("dialog.card.save").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("dialog.card.save").fetchSemanticsNodes().isEmpty() }
            assertEquals("Исправленный перевод слова", db.getCardsByIds(listOf(system.id)).single().translation)
            rule.onNode(hasText("Верно") and hasAnyAncestor(hasTestTag("training.result"))).assertIsDisplayed()
            rule.onNodeWithTag("training.next").assertIsEnabled()
            rule.onNodeWithText("Исправленный перевод слова").assertExists()
            assertEquals(before, db.getScheduledCardsByIds(ids))
            rule.onNodeWithTag("training.manage").performClick()
            rule.onNodeWithTag("training.importList").performClick()
            rule.onNodeWithTag("dialog.importList.text").performTextReplacement("\"我\";\"wǒ\";\"Импортированный перевод\"\n\"龘龘\";\"dá\";\"Исправленный дракон\"")
            rule.onNodeWithTag("dialog.importList.correctTranslation").assertDoesNotExist()
            rule.onNodeWithTag("dialog.importList.save").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("dialog.importList.save").fetchSemanticsNodes().isEmpty() }
            rule.onNode(hasText("Верно") and hasAnyAncestor(hasTestTag("training.result"))).assertIsDisplayed()
            rule.onNodeWithTag("training.next").assertIsEnabled()
            assertEquals(before, db.getScheduledCardsByIds(ids))
            assertEquals("Импортированный перевод", db.getCardsByIds(listOf(system.id)).single().translation)
            assertEquals("Исправленный дракон", db.getCardsByIds(listOf(custom)).single().translation)
            rule.onNodeWithTag("training.ai").performClick()
            rule.onNodeWithTag("training.ai.check").performClick()
            assertTrue(copied().contains("Импортированный перевод"))
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getScheduledCardsByIds(listOf(system.id)).single().cycleCorrect == 3 }
            clear()
            val beforePhraseSession = db.getScheduledCardsByIds(ids)
            mount(LocalTrainingMode.NEW_PHRASES)
            rule.onNodeWithTag("training.ai").assertDoesNotExist()
            (0..1).forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.check").performClick()
            edit()
            rule.onNodeWithTag("dialog.phrase.translation").performScrollTo().performTextReplacement("Исправленный перевод фразы")
            rule.onNodeWithTag("dialog.phrase.save").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("dialog.phrase.save").fetchSemanticsNodes().isEmpty() }
            rule.onNode(hasText("Верно") and hasAnyAncestor(hasTestTag("training.result"))).assertIsDisplayed()
            rule.onNodeWithTag("training.next").assertIsEnabled()
            rule.onNodeWithText("Исправленный перевод фразы").assertExists()
            rule.onNodeWithTag("training.ai").performClick()
            rule.onNodeWithTag("training.ai.check").performClick()
            assertTrue(copied().contains("Исправленный перевод фразы"))
            assertEquals(ids.toSet(), db.getPhraseTrainingPhrases(set, "ru", true).single().linkedCardIds.toSet())
            assertEquals(beforePhraseSession, db.getScheduledCardsByIds(ids))
            assertEquals(beforePhrase, db.getSentenceOrderLevels())
        } finally { clear(); db.close(); directory.deleteRecursively() }
    }
}
