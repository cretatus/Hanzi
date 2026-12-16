package ru.kuzmin.hanzi

import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class PhraseWordColorsUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun listAndDetailsShowThreeColorsAndRefreshAfterWordIntroduction() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val own = db.createSet("Word colors ${System.nanoTime()}", "")
            val ids = listOf("甲甲", "乙乙", "丙丙").map { db.addCard(own, it, "test", "test", "") }
            val now = System.currentTimeMillis()
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).mapIndexed { index, card -> when (index) {
                0 -> CardScheduler().scheduleManualReview(card, 86_400_000, now)
                1 -> card.copy(status = CardStatus.LEARNING)
                else -> card
            } })
            val phrase = db.savePhrase(DictionaryPhrase(setId = own, textKey = "story", number = 1,
                content = "甲甲乙乙丙丙。", pinyin = "", translation = "Color check", construction = ""), ids)
            db.setApplicationLanguage(AppLanguage.RUSSIAN)
            db.saveTrainingSettings(TrainingSettings(knownHskLevel = 0, workingStackSize = 20, autoPronounce = false))
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            rule.waitUntil(30_000) {
                runCatching { rule.onAllNodesWithTag("home.list").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.tile.$own"))
            rule.onNodeWithTag("dictionary.tile.$own").performClick()
            rule.onNodeWithTag("set.phrases").performClick()
            fun colors(): List<Color> = rule.onAllNodesWithTag("phrase.words.$phrase", useUnmergedTree = true).fetchSemanticsNodes().last()
                .config[SemanticsProperties.Text].single().spanStyles.map { it.item.color }
            val original = colors()
            assertEquals(3, original.distinct().size)
            assertEquals(Color(0xFF25804F), original[0])
            ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("screencap -p /data/local/tmp/hanzi-phrase-words.png")).use { it.readBytes() }
            rule.onNodeWithText("Свойства и статистика").performClick()
            assertEquals(original, colors())
            rule.onNodeWithText("Закрыть").performClick()
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("set.phrases").fetchSemanticsNodes().isNotEmpty() }
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(ids[2])).map { it.copy(status = CardStatus.LEARNING) })
            rule.onNodeWithTag("set.phrases").performClick()
            assertEquals(listOf(original[0], original[1], original[1]), colors())
        } finally {
            runCatching { rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() } }
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
