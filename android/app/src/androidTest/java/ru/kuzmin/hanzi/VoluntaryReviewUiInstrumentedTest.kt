package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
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

class VoluntaryReviewUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun rankedReviewRestartsTimersRepairsErrorsAndPreservesTheMainSession() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "voluntary-review-${System.nanoTime()}").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val clock = MutableTrainingClock(now)
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }, clock)
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            assertTrue(db.getVoluntaryReviewCardIds().isEmpty())
            val general = db.createSet("Review general fixture", "")
            val local = db.createSet("Review local fixture", "")
            val a = db.addCard(general, "测甲", "cèjiǎ", "А", "")
            val b = db.addCard(general, "测乙", "cèyǐ", "Б", "")
            val c = db.addCard(local, "测丙", "cèbǐng", "В", "")
            val d = db.addCard(general, "测丁", "cèdīng", "Г", "")
            val active = db.addCard(general, "测戊", "cèwù", "Д", "")
            val due = db.addCard(general, "测己", "cèjǐ", "Е", "")
            db.saveScheduledCards(listOf(a, b, c, d).map {
                ScheduledCard(it, if (it == d) CardStatus.MASTERED else CardStatus.REVIEW_WAITING,
                    repeatLevel = 2, reviewIntervalMillis = 200_000, nextReviewAt = now + 100_000,
                    globalCorrectStreak = 8, successfulReviewCycles = 3)
            } + ScheduledCard(active, CardStatus.LEARNING) +
                ScheduledCard(due, CardStatus.REVIEW_WAITING, nextReviewAt = now))
            db.recordAnswer(a, false, exerciseType = "HANZI_TO_PINYIN")
            db.writableDatabase.execSQL("UPDATE training_answers SET answered_at = ? WHERE card_id = ?",
                arrayOf(now - 31L * 24 * 60 * 60 * 1000, a))
            db.recordAnswer(a, false, exerciseType = "HANZI_TO_PINYIN")
            db.recordAnswer(a, true, exerciseType = "HANZI_TO_PINYIN")
            db.recordAnswer(b, false, exerciseType = "HANZI_TO_PINYIN")
            db.recordAnswer(b, false, exerciseType = "HANZI_TO_PINYIN")
            db.recordAnswer(b, true, exerciseType = "HANZI_TO_PINYIN")
            db.recordAnswer(c, true, exerciseType = "HANZI_TO_PINYIN")
            assertEquals(listOf(b, a, c, d), db.getVoluntaryReviewCardIds())
            assertEquals(listOf(c, b, a, d), db.getVoluntaryReviewCardIds(local))
            db.linkExistingCard(local, c)
            assertEquals(listOf(c, b, a, d), db.getVoluntaryReviewCardIds(local))
            db.saveTrainingSettings(TrainingSettings(6, 20, autoPronounce = false))
            val session = TrainingSession(ExerciseType.HANZI_TO_TRANSLATION, listOf(active), 2)
            db.saveTrainingSession(session)
            val before = db.getScheduledCardsByIds(listOf(a, b, c, d, active, due)).associateBy { it.cardId }
            rule.runOnUiThread { rule.activity.setContent { HanziTheme { HanziApp(db, clock) } } }
            rule.onNodeWithTag("home.review").performClick()
            fun waitForCard(id: Long) {
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.card.$id").fetchSemanticsNodes().isNotEmpty() }
            }
            waitForCard(b)
            assertEquals(before, db.getScheduledCardsByIds(before.keys).associateBy { it.cardId })
            val confusedIds=mutableSetOf<Long>()
            fun answer(correct: Boolean) {
                if (correct) rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
                else {
                    val option=rule.onAllNodes(hasTestTag("training.answer.0") or hasTestTag("training.answer.1"))[0]
                    fun texts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> =
                        node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text }+
                            node.children.flatMap(::texts)
                    val optionText=texts(option.fetchSemanticsNode()).joinToString("")
                    db.getTextImportCards().filter { it.hanzi==optionText || it.pinyin==optionText || optionText in translationSenses(it.translation) }
                        .forEach { confusedIds += it.id }
                    option.performClick()
                }
                rule.onNodeWithTag("training.next").performClick()
            }
            answer(true)
            waitForCard(a)
            val renewed = db.getScheduledCardsByIds(listOf(b)).single()
            assertEquals(now + 200_000, renewed.nextReviewAt)
            assertEquals(before.getValue(b).repeatLevel, renewed.repeatLevel)
            assertEquals(before.getValue(b).successfulReviewCycles, renewed.successfulReviewCycles)
            answer(false)
            waitForCard(c)
            val repaired = db.getScheduledCardsByIds(listOf(a)).single()
            assertEquals(CardStatus.LEARNING, repaired.status)
            assertEquals(0, repaired.cycleCorrect)
            assertEquals(0, repaired.globalCorrectStreak)
            assertEquals(0L, repaired.nextReviewAt)
            assertTrue(a in db.getAvailableTrainingCardIds(7))
            assertTrue(db.getScheduledTrainingCards(7).any { it.cardId == a && it.cycleCorrect == 0 })
            answer(true)
            waitForCard(d)
            answer(true)
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("review.completed").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(CardStatus.REVIEW_WAITING, db.getScheduledCardsByIds(listOf(d)).single().status)
            assertNull(db.getTrainingSession())
            for(id in listOf(active,due)) {
                val state=db.getScheduledCardsByIds(listOf(id)).single()
                if(id in confusedIds) {
                    assertEquals(CardStatus.LEARNING,state.status)
                    assertEquals(before.getValue(id).totalErrors+1,state.totalErrors)
                } else assertEquals(before.getValue(id),state)
            }
            rule.onNodeWithText("← Назад").performClick()
            rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.tile.$local"))
            rule.onNodeWithTag("dictionary.learn.$local").performClick()
            rule.onNodeWithTag("learn.reviewWords").performClick()
            waitForCard(c)
            answer(true)
            waitForCard(b) // Local dictionary exhausted: continue with the global ranking.
            assertNull(db.getTrainingSession())
        } finally {
            clear()
            db.close()
            directory.deleteRecursively()
        }
    }
}
