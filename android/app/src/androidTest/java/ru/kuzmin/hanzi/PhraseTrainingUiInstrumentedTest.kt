package ru.kuzmin.hanzi

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseTrainingUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun allAndNewModesUseDifferentQueuesWithoutResettingProgress() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val previousSettings = database.getTrainingSettings()
        val previousLanguage = database.getApplicationLanguage()
        val setId = database.createSet("Phrase queue UI ${System.nanoTime()}", "")
        try {
            val catalog = database.getTextImportCards()
            val words = listOf("我", "喝", "茶").map { hanzi -> catalog.first { it.hanzi == hanzi && it.isSystem } }
            words.forEach { database.linkExistingCard(setId, it.id) }
            database.saveScheduledCards(database.getScheduledCardsByIds(words.map { it.id }).map {
                it.copy(status=ru.kuzmin.hanzi.training.CardStatus.REVIEW_WAITING,
                    nextReviewAt=System.currentTimeMillis()+86_400_000,reviewIntervalMillis=86_400_000)
            })
            fun phrase(number: Int, text: String, translation: String) = database.savePhrase(DictionaryPhrase(
                setId = setId, textKey = "queue-ui", number = number, content = text,
                pinyin = "", translation = translation, construction = "",
            ), words.map { it.id })
            val practised = phrase(1, "我喝茶。", "Проверка очереди: выученная фраза")
            phrase(2, "我喝茶，我喝茶。", "Проверка очереди: новая фраза")
            repeat(3) {
                database.recordPhraseAnswer(practised, true)
                database.recordSentenceOrderAnswer(practised, true)
            }
            database.recordSentenceOrderAnswer(practised,true,true,3,2)
            database.setApplicationLanguage(AppLanguage.RUSSIAN)
            database.saveTrainingSettings(TrainingSettings(
                knownHskLevel = 6, workingStackSize = 20, autoPronounce = false,
                phraseTrainingUserTextsOnly = true, phraseCorrectAnswersRequired = 3,
            ))
            val beforePhraseProgress = database.getPhraseLearningStreaks()
            val beforeWords = database.getScheduledCardsByIds(words.map { it.id }).sortedBy { it.cardId }
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            fun start(mode: String) {
                rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.learn.$setId"))
                rule.onNodeWithTag("dictionary.learn.$setId").performClick()
                rule.onNodeWithTag(mode).performClick()
                rule.waitUntil(30_000) {
                    rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty()
                }
            }
            start("learn.allPhrases")
            rule.onNodeWithText("Проверка очереди: выученная фраза").assertIsDisplayed()
            rule.awaitExerciseSeries("/2",substring=true)
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            start("learn.newPhrases")
            rule.onNodeWithText("Проверка очереди: новая фраза").assertIsDisplayed()
            rule.awaitExerciseSeries("/2",substring=true)
            assertEquals(beforePhraseProgress, database.getPhraseLearningStreaks())
            assertEquals(beforeWords, database.getScheduledCardsByIds(words.map { it.id }).sortedBy { it.cardId })
        } finally {
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            database.deleteSet(setId)
            database.setApplicationLanguage(previousLanguage)
            if (previousSettings != null) database.saveTrainingSettings(previousSettings)
            else database.writableDatabase.delete("training_settings", null, null)
            database.close()
        }
    }
}
