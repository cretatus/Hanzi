package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class WordChoiceFeedbackUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun revealsChoiceSourcesPenalizesOnlySelectedDistractorAndSpeaksRightPinyin() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "choice-feedback-${System.nanoTime()}").apply { mkdirs() }
        val db = HanziDatabase(object : ContextWrapper(target) { override fun getDatabasePath(name: String) = File(directory, name) })
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            val set = db.createSet("Choice feedback", "")
            val extraSet = db.createSet("Matching extras", "")
            val words = (0 until 8).map { (0x9F80 + it).toChar().toString().repeat(2) }
            val translations = words.indices.map { i -> if (i == 0 || i >= 3)
                "перевод$i: " + "длинное словарное значение для проверки неподвижных кнопок ".repeat(4) else "перевод$i" }
            val ids = words.mapIndexed { i, word -> db.addCard(if (i < 5) set else extraSet, word, "pinyin$i", translations[i], "") }
            val config = SchedulerConfig(correctAnswersPerCycle = 6, reviewStartingCorrectAnswers = 4)
            fun mountChoice(type: ExerciseType = ExerciseType.HANZI_TO_TRANSLATION) {
                val cards = db.getCardsByIds(ids.take(5))
                val states = db.getScheduledCardsByIds(ids.take(5))
                db.saveTrainingSession(TrainingSession(type, listOf(ids[0]), 0))
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Surface {
                    Training(cards, states, 7, set, null, null, LocalTrainingMode.WORDS, false, emptyList(),
                        PhraseVocabulary(), config, 3, false, "ru", db, SystemTrainingClock, {}, {}, hanziFontMode = HanziFontMode.HANDWRITTEN)
                } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.answer.correct").fetchSemanticsNodes().isNotEmpty() }
            }
            fun reset() { db.clearTrainingPlan(); db.saveScheduledCards(ids.take(5).mapIndexed { i, id ->
                if (i == 2) ScheduledCard(id, CardStatus.REVIEW_WAITING, nextReviewAt = System.currentTimeMillis() + 100_000, reviewIntervalMillis = 200_000)
                else ScheduledCard(id, CardStatus.LEARNING, cycleCorrect = 3)
            }) }
            reset()
            mountChoice()
            fun textLayout(tag: String): TextLayoutResult {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                return layouts.single()
            }
            assertTrue(textLayout("training.question").layoutInput.style.fontSize.value >= 48f)
            fun answerBounds() = rule.onAllNodes(SemanticsMatcher("answer buttons") {
                it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.answer.")
            }).fetchSemanticsNodes().associate { it.config[SemanticsProperties.TestTag] to it.boundsInRoot }
            val boundsBefore = answerBounds()
            assertEquals(5, boundsBefore.size)
            val upperBefore = rule.onNodeWithTag("training.choice.upper").fetchSemanticsNode().boundsInRoot
            val resultBefore = rule.onNodeWithTag("training.result").fetchSemanticsNode().boundsInRoot
            boundsBefore.keys.forEach { rule.onNodeWithTag(it).assertIsDisplayed() }
            rule.onAllNodes(hasTestTag("training.option.details.0"), useUnmergedTree = true).assertCountEquals(0)
            rule.onNodeWithText("перевод2").assertIsDisplayed().performClick()
            assertEquals(boundsBefore, answerBounds())
            assertEquals(upperBefore, rule.onNodeWithTag("training.choice.upper").fetchSemanticsNode().boundsInRoot)
            assertEquals(resultBefore, rule.onNodeWithTag("training.result").fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithTag("training.next").assertIsDisplayed()
            val mainScroll = rule.onNodeWithTag("training.content").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals(0f, mainScroll.maxValue(), 0f)
            assertEquals(5, rule.onAllNodes(SemanticsMatcher("choice details") {
                it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { "" }.startsWith("training.option.details.")
            }, useUnmergedTree = true).fetchSemanticsNodes().size)
            rule.onNodeWithText("${words[2]} · pinyin2").assertExists()
            fun indexWithPrimary(text: String): Int = (0..4).first { index ->
                rule.onNodeWithTag("training.option.primary.$index").fetchSemanticsNode().config[SemanticsProperties.Text].any { it.text.trim() == text.trim() }
            }
            assertEquals(20f, textLayout("training.option.primary.${indexWithPrimary("перевод2")}").layoutInput.style.fontSize.value, 0.01f)
            assertEquals(15f, textLayout("training.option.details.${indexWithPrimary("перевод2")}").layoutInput.style.fontSize.value, 0.01f)
            assertEquals(18f, textLayout("training.feedback.pinyin").layoutInput.style.fontSize.value, 0.01f)
            fun findScroll(node: SemanticsNode): ScrollAxisRange? =
                if (SemanticsProperties.VerticalScrollAxisRange in node.config) node.config[SemanticsProperties.VerticalScrollAxisRange]
                else node.children.firstNotNullOfOrNull(::findScroll)
            fun scroll(tag: String) = checkNotNull(findScroll(rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()))
            val longPrimary = indexWithPrimary(translations[0])
            val primaryScroll = scroll("training.option.primary.$longPrimary")
            assertTrue(primaryScroll.maxValue() > 0)
            rule.onNodeWithTag("training.option.primary.$longPrimary").performClick()
            rule.waitUntil(5_000) { primaryScroll.value() > 0 }
            assertEquals(boundsBefore, answerBounds())
            rule.onNodeWithTag("training.option.primary.${indexWithPrimary("перевод2")}").performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getScheduledCardsByIds(listOf(ids[2])).single().status == CardStatus.LEARNING }
            assertEquals(0, db.getScheduledCardsByIds(listOf(ids[0])).single().cycleCorrect)
            assertEquals(4, db.getScheduledCardsByIds(listOf(ids[2])).single().cycleCorrect)
            assertEquals(3, db.getScheduledCardsByIds(listOf(ids[1])).single().cycleCorrect)
            assertTrue(ids[2] in db.getAvailableTrainingCardIds(7))
            clear()
            reset()
            mountChoice()
            rule.onNodeWithText("перевод1").assertIsDisplayed().performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getScheduledCardsByIds(listOf(ids[1])).single().cycleCorrect == 2 }
            assertEquals(0, db.getScheduledCardsByIds(listOf(ids[0])).single().cycleCorrect)
            clear()
            reset()
            mountChoice(ExerciseType.TRANSLATION_TO_HANZI)
            assertTrue(textLayout("training.question").layoutInput.style.fontSize.value < 34f)
            rule.onNodeWithTag("training.answer.correct").assertIsDisplayed().performClick()
            val hintIndex = indexWithPrimary(words[0])
            assertEquals(36f, textLayout("training.option.primary.$hintIndex").layoutInput.style.fontSize.value, 0.01f)
            val hintScroll = scroll("training.option.details.$hintIndex")
            val stationaryPrimary = scroll("training.option.primary.$hintIndex")
            assertTrue(hintScroll.maxValue() > 0)
            rule.onNodeWithTag("training.option.details.$hintIndex").performClick()
            rule.waitUntil(5_000) { hintScroll.value() > 0 }
            assertEquals(0f, stationaryPrimary.value(), 0f)
            rule.onNodeWithTag("training.option.primary.$hintIndex").performClick()
            clear()
            reset()
            mountChoice(ExerciseType.PINYIN_TO_HANZI)
            assertEquals(34f, textLayout("training.question").layoutInput.style.fontSize.value, 0.01f)
            clear()
            val before = db.getScheduledCardsByIds(listOf(ids[1])).single()
            runCatching { db.withAnswerTransaction { db.recordConfusedChoice(ids[1], config, System.currentTimeMillis()); error("rollback fixture") } }
            assertEquals(before, db.getScheduledCardsByIds(listOf(ids[1])).single())
            val longPinyin = "chuáng chuáng chuáng chuáng chuáng"
            val cards = db.getCardsByIds(ids).map { if (it.id == ids[0]) it.copy(hanzi = "床床床床床", pinyin = longPinyin) else it }
            val spoken = mutableListOf<String>()
            fun mountMatching(pinyin: Boolean) {
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Surface {
                    var board by remember { mutableStateOf(WordMatchingBoard(ids, ids)) }
                    WordMatchingExercise(cards, null, board, true, {}, { spoken += it }, {},
                        { board = it }, { _, _, after -> board = after; true }, {}, {}, pinyinMode = pinyin)
                } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.word.${ids[0]}").fetchSemanticsNodes().isNotEmpty() }
            }
            mountMatching(false)
            val sizeBefore = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.hanzi.${ids[0]}", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(sizeBefore) }
            rule.onNodeWithTag("matching.pinyin.${ids[0]}", useUnmergedTree = true).assertDoesNotExist()
            rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.pinyin.${ids[0]}", useUnmergedTree = true).assertTextEquals(longPinyin)
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.pinyin.${ids[0]}", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("layout=${layouts.single().size}, height=${layouts.single().didOverflowHeight}, width=${layouts.single().didOverflowWidth}, style=${layouts.single().layoutInput.style}, constraints=${layouts.single().layoutInput.constraints}, lineRight=${layouts.single().getLineRight(0)}", layouts.single().hasVisualOverflow)
            val sizeAfter = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.hanzi.${ids[0]}", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(sizeAfter) }
            assertEquals(sizeBefore.single().layoutInput.style.fontSize, sizeAfter.single().layoutInput.style.fontSize)
            val ordinaryBefore = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.hanzi.${ids[1]}", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(ordinaryBefore) }
            rule.onNodeWithTag("matching.word.${ids[1]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[1]}").performClick()
            val ordinaryAfter = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.hanzi.${ids[1]}", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(ordinaryAfter) }
            assertEquals(28f, ordinaryBefore.single().layoutInput.style.fontSize.value, 0.01f)
            assertEquals(ordinaryBefore.single().layoutInput.style.fontSize, ordinaryAfter.single().layoutInput.style.fontSize)
            clear()
            spoken.clear()
            mountMatching(true)
            rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
            assertTrue(spoken.isEmpty())
            rule.onNodeWithTag("matching.translation.${ids[1]}").performClick()
            assertEquals(listOf(words[1]), spoken)
        } finally { clear(); db.close(); directory.deleteRecursively() }
    }
}
