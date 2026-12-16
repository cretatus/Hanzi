package ru.kuzmin.hanzi

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class PhraseDuplicatesUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun legacyDuplicatesAppearOnceButErrorRetriesRemainAndNewModeUsesSameRepresentative() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val setName = "Duplicate queue UI ${System.nanoTime()}"
            val setId = db.createSet(setName, "")
            val cards = listOf("我", "喝", "茶").map { word -> db.getTextImportCards().first { it.hanzi == word && it.isSystem } }
            cards.forEach { db.linkExistingCard(setId, it.id) }
            fun add(number: Int, content: String) = db.savePhrase(DictionaryPhrase(
                setId = setId, textKey = "duplicate-queue", number = number, content = content,
                pinyin = "", translation = "Проверка повторов", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "我喝茶", orderingTokens = listOf("我", "喝", "茶"))),
            ), cards.map { it.id })
            val canonical = add(1, "“我喝茶。")
            val duplicate = add(2, "我 喝茶！")
            db.saveTrainingSettings(TrainingSettings(6, 20, autoPronounce = false, phraseTrainingUserTextsOnly = true))
            db.setApplicationLanguage(AppLanguage.RUSSIAN)
            rule.activityRule.scenario.recreate()
            fun start(mode: String) {
                rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.learn.$setId"))
                rule.onNodeWithTag("dictionary.learn.$setId").performClick()
                rule.onNodeWithTag(mode).performClick()
            }
            start("learn.allPhrases")
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Осталось: 1").assertExists()
            assertEquals(2, db.getPhrases(setId).size)
            fun answer(correct: Boolean) {
                rule.waitUntil(20_000) {
                    rule.onAllNodes(hasTestTag("training.order.token.0") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                val matcher = SemanticsMatcher("answer token") {
                    it.config.getOrElse(SemanticsProperties.TestTag) { "" }.let { tag ->
                        tag.startsWith("training.order.token.") && !tag.substringAfterLast('.').startsWith("x")
                    }
                }
                val tags = rule.onAllNodes(matcher).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
                    .sortedBy { it.substringAfterLast('.').toInt() }
                (if (correct) tags else tags.reversed()).forEach { rule.onNodeWithTag(it).performScrollTo().performClick() }
                rule.onNodeWithTag("training.order.check").performScrollTo().performClick()
            }
            answer(false)
            rule.onNodeWithText("Осталось: 2").assertExists()
            rule.onNodeWithTag("training.next").performScrollTo().performClick()
            rule.waitForIdle()
            answer(true)
            rule.onNodeWithText("Осталось: 1").assertExists()
            rule.onNodeWithTag("training.next").performScrollTo().performClick()
            rule.waitForIdle()
            answer(true)
            rule.onNodeWithText("Осталось: 0").assertExists()
            rule.onNodeWithTag("training.next").performScrollTo().performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Хорошо").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Хорошо").performClick()
            assertEquals(2, db.getPhraseLearningStreaks()[canonical])
            assertFalse(duplicate in db.getPhraseLearningStreaks())
            assertEquals(2, db.getPhrases(setId).size)
            // Complete the representative. Its untouched duplicate must not return in New phrases.
            db.recordPhraseAnswer(canonical, true)
            db.recordSentenceOrderAnswer(canonical, true)
            start("learn.newPhrases")
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Тренировка: $setName").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.order.check").assertDoesNotExist()
            assertEquals(3, db.getPhraseLearningStreaks()[canonical])
            assertFalse(duplicate in db.getPhraseLearningStreaks())
        } finally {
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
