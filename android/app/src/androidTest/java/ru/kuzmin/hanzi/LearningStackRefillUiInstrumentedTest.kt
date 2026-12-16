package ru.kuzmin.hanzi

import android.content.ContextWrapper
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

class LearningStackRefillUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun newPhrasesAndTheirMatchingReplenishLocalWordsAndUnlockWaitingPhrases() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "refill-${System.nanoTime()}").apply { mkdirs() }
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        })
        try {
            val now = System.currentTimeMillis()
            val set = db.createSet("Refill fixture", "")
            val words = (0 until 13).map { (0x9F80 + it).toChar().toString().repeat(2) }
            val ids = words.mapIndexed { i, word -> db.addCard(set, word, "test$i", "перевод$i", "") }
            db.saveScheduledCards(ids.mapIndexed { i, id -> when {
                i < 2 -> ScheduledCard(id, CardStatus.LEARNING, cycleCorrect = 4)
                i >= 6 -> ScheduledCard(id, CardStatus.REVIEW_WAITING, nextReviewAt = now + 86_400_000)
                else -> ScheduledCard(id)
            } })
            val foreignSet = db.createSet("Foreign fixture", "")
            val foreign = db.addCard(foreignSet, "龘龘", "test", "чужое", "")
            fun phrase(index: Int) = db.savePhrase(DictionaryPhrase(setId = set, textKey = "fixture", number = index + 1,
                content = words[index * 2] + words[index * 2 + 1] + "。", pinyin = "", translation = "фраза$index", construction = ""),
                ids.subList(index * 2, index * 2 + 2))
            val phraseIds = (0..2).map(::phrase)
            val pool = db.getPhraseTrainingPhrases(set, "ru", true)
            val vocabulary = PhraseVocabulary(db.getKnownPhraseCards(1, emptySet()).map { it.hanzi })
            val initial = db.getCardsByIds(ids.take(2))
            rule.runOnUiThread { rule.activity.setContent { HanziTheme { Surface {
                Training(initial, db.getPhraseTrainingScheduledCards(set), 1, null, set, "Refill fixture",
                    LocalTrainingMode.NEW_PHRASES, true, pool, vocabulary, SchedulerConfig(workingStackSize = 2),
                    3, false, "ru", db, SystemTrainingClock, {}, {}, wordExercisesAfterMatching = false)
            } } } }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Новых фраз: 1").assertExists()
            (0..1).forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.check").performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.word.${ids[2]}").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(listOf(CardStatus.LEARNING, CardStatus.LEARNING), db.getScheduledCardsByIds(ids.subList(2, 4)).map { it.status })
            assertEquals(CardStatus.NEW, db.getScheduledCardsByIds(listOf(foreign)).single().status)
            assertTrue(phraseIds[0] in db.getLearnedPhraseIds(phraseIds))
            val boardIds = rule.onAllNodes(SemanticsMatcher("matching words") {
                it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { "" }.startsWith("matching.word.")
            }).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag].substringAfterLast('.').toLong() }
            assertEquals(7, boardIds.size)
            assertTrue(boardIds.containsAll(ids.subList(2, 4)))
            db.saveScheduledCards(db.getScheduledCardsByIds(ids.subList(2, 4)).map { it.copy(cycleCorrect = 4) })
            boardIds.forEach { id ->
                rule.onNodeWithTag("matching.word.$id").performScrollTo().performClick()
                rule.onNodeWithTag("matching.translation.$id").performScrollTo().performClick()
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
            }
            assertEquals(2, db.getScheduledCardsByIds(ids).count { it.status == CardStatus.LEARNING })
            assertTrue(db.getScheduledCardsByIds(ids.subList(4, 6)).all { it.status == CardStatus.LEARNING })
            rule.onNodeWithTag("matching.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.question").assertTextEquals("фраза1")
            rule.onNodeWithText("Новых фраз: 2").assertExists()
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.close()
            directory.deleteRecursively()
        }
    }
}
