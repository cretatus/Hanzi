package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.DictionaryPhrase
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.SentenceOrderTask
import ru.kuzmin.hanzi.training.SentenceSlots
import ru.kuzmin.hanzi.training.makeWordAssemblyTask

/** Input forms are the same composables used by ordinary and educational practice. */
class ExerciseInputRegressionUiTest {
    @Test fun phraseWritingTracesThenAllowsCanvasDrawAndRepeatsOnError() {
        val character = WritingCharacter("二",
            listOf("M 150 760 L 874 760", "M 150 500 L 874 500"),
            listOf(listOf(150f, 331f, 512f, 693f, 874f).map { androidx.compose.ui.geometry.Offset(it, 760f) },
                listOf(150f, 331f, 512f, 693f, 874f).map { androidx.compose.ui.geometry.Offset(it, 500f) }))
        val credits = mutableListOf<Int>()
        val gen = mutableIntStateOf(0)
        rule.setContent { MaterialTheme { Column {
            key(gen.intValue) {
                WritingAnswerField(character, character.strokes.size, phraseWriting = true,
                    onCompleted = { credits.add(it) })
            }
        } } }

        fun canvasSize() = rule.onNodeWithTag("writing.canvas").fetchSemanticsNode().size
        fun canvasStroke(points: List<androidx.compose.ui.geometry.Offset>) {
            val cs = canvasSize()
            rule.onNodeWithTag("writing.canvas").performTouchInput {
                val mapped = points.map { androidx.compose.ui.geometry.Offset(
                    it.x / 1024f * cs.width, (900f - it.y) / 1024f * cs.height) }
                down(mapped.first())
                mapped.drop(1).forEach { p -> moveTo(p) }
                up()
            }
        }
        fun wrongStroke() {
            val cs = canvasSize()
            rule.onNodeWithTag("writing.canvas").performTouchInput {
                val a = androidx.compose.ui.geometry.Offset(cs.width * 0.1f, cs.height * 0.92f)
                val b = androidx.compose.ui.geometry.Offset(cs.width * 0.9f, cs.height * 0.92f)
                down(a); moveTo(androidx.compose.ui.geometry.Offset((a.x + b.x) / 2, a.y)); moveTo(b); up()
            }
        }
        fun traceAll() {
            character.medians.forEach { canvasStroke(it) }
        }

        repeat(3) { attempt ->
            wrongStroke()
            if (attempt < 2) rule.onNodeWithText("Снова").performClick()
        }
        rule.onNodeWithText("Подсказка: обведите иероглиф по трафарету.").assertExists()
        traceAll()
        assertEquals(emptyList<Int>(), credits)
        rule.onNodeWithText("Напишите иероглиф самостоятельно. После каждой черты появится образец.").assertExists()

        wrongStroke()
        assertEquals(emptyList<Int>(), credits)
        rule.onNodeWithText("Подсказка: обведите иероглиф по трафарету.").assertExists()

        traceAll()
        assertEquals(emptyList<Int>(), credits)
        character.medians.forEach { canvasStroke(it) }
        assertEquals(listOf(-1), credits)

        rule.runOnUiThread { credits.clear(); gen.intValue++ }
        character.medians.forEach { canvasStroke(it) }
        assertEquals(listOf(1), credits)
    }
    @Test fun keyboardPhraseAfterCheckShowsOnlyAnswerLine() {
        val task = SentenceOrderTask(listOf("到", "学"), setOf(0), listOf("0|到"), "到学")
        val phrase = DictionaryPhrase(setId = 1, textKey = "kb-ui", number = 1, content = "到学",
            pinyin = "", translation = "", construction = "")
        val question = TrainingQuestion(card, ExerciseType.KEYBOARD_PHRASE, "Перевод", "到 学", emptyList(),
            phrase = phrase, sentenceOrderTask = task)
        rule.setContent { MaterialTheme { KeyboardAnswerField(question, question.correctAnswer) {} } }
        rule.onNodeWithTag("training.keyboardPhrase.template").assertDoesNotExist()
        rule.onNodeWithTag("training.keyboardPhrase.input").assertDoesNotExist()
        rule.onNodeWithText("Правильный ответ: 到").assertIsDisplayed()
    }
    @get:Rule val rule = createComposeRule()
    private val card = HanziCard(1, "你好", "nǐ hǎo", "здравствуйте")

    @Test fun keyboardHanziAcceptsAnAnswerAndShowsFeedback() {
        keyboard(ExerciseType.KEYBOARD_HANZI, card.hanzi, card.hanzi)
    }

    @Test fun keyboardPinyinAcceptsMarkedTones() {
        keyboard(ExerciseType.KEYBOARD_PINYIN, card.pinyin, card.pinyin)
    }

    private fun keyboard(type: ExerciseType, expected: String, entered: String) {
        val question = TrainingQuestion(card, type, card.translation, expected, emptyList())
        var result: String? = null
        rule.setContent {
            MaterialTheme {
                var checked by remember { mutableStateOf<String?>(null) }
                KeyboardAnswerField(question, checked) { answer -> result = answer; checked = answer }
            }
        }
        rule.onNodeWithText("Проверить").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput(entered)
        rule.onNodeWithText("Проверить").performClick()
        rule.runOnIdle { assertEquals(expected, result) }
        rule.onNodeWithText("Правильный ответ: $expected").assertExists()
    }

    @Test fun multiSyllableToneGridChecksSelectedTones() {
        val question = TrainingQuestion(card, ExerciseType.HANZI_TO_TONE_GRID, card.hanzi, card.pinyin, emptyList())
        var result: String? = null
        rule.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    var checked by remember { mutableStateOf<String?>(null) }
                    ToneGridAnswerField(question, checked, false, { answer -> result = answer; checked = answer }, {}, Modifier.weight(1f))
                }
            }
        }
        rule.onNodeWithText("Проверить").assertIsNotEnabled()
        rule.onNodeWithText("nǐ").performClick()
        rule.onNodeWithText("Проверить").assertIsNotEnabled()
        rule.onNodeWithText("hǎo").performClick()
        rule.onNodeWithText("Проверить").performClick()
        rule.runOnIdle { assertEquals(card.pinyin, result) }
        rule.onNodeWithText("${card.pinyin}\n${card.translation}").assertExists()
    }

    @Test fun keyboardPhraseFillsTwoGaps() {
        val task = SentenceOrderTask(listOf("我", "喜欢", "茶"), setOf(0, 2), emptyList(), "我喜欢茶")
        val question = TrainingQuestion(card, ExerciseType.KEYBOARD_PHRASE, "Я люблю чай", "我喜欢茶", emptyList(), sentenceOrderTask = task)
        var result: String? = null
        rule.setContent { MaterialTheme { KeyboardAnswerField(question, null) { result = it } } }
        val input = rule.onNodeWithTag("training.keyboardPhrase.input")
        val first = rule.onNodeWithTag("training.keyboardPhrase.gap.0")
        val second = rule.onNodeWithTag("training.keyboardPhrase.gap.2")
        val check = rule.onNodeWithTag("training.keyboardPhrase.check")
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        first.assertIsSelected()
        input.performTextInput("我")
        first.assertTextContains("我")
        check.assertIsNotEnabled()
        second.performClick().assertIsSelected()
        input.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        input.performTextInput("茶")
        second.assertTextContains("茶")
        first.performClick().performClick().assertIsSelected()
        input.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("我")))
        check.performClick()
        rule.runOnIdle { assertEquals(question.correctAnswer, result) }
    }

    @Test fun wordAssemblyUsesTenDistractorsAndSupportsUndo() {
        val task = makeWordAssemblyTask(card.hanzi, emptyList(), kotlin.random.Random(1))
        val question = TrainingQuestion(card, ExerciseType.WORD_ASSEMBLY, card.translation, card.hanzi, emptyList(),
            orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
        var result: String? = null
        rule.setContent { MaterialTheme { Column {
            var slots by remember { mutableStateOf(SentenceSlots()) }
            var checked by remember { mutableStateOf<String?>(null) }
            SentenceAssemblyContent(question, slots, checked, { slots = it }, {})
            ExerciseAssemblyFooter(question, checked, slots, { slots = it }) { result = it; checked = it }
        } } }
        rule.onNodeWithText("Лишних иероглифов: 10").assertExists()
        rule.onNodeWithTag("training.order.check").assertIsNotEnabled()
        rule.onNodeWithTag("training.order.token.0").performClick()
        rule.onNodeWithTag("training.order.undo").performClick()
        rule.onNodeWithTag("training.order.token.0").performClick()
        rule.onNodeWithTag("training.order.token.1").performClick()
        rule.onNodeWithTag("training.order.check").performClick()
        rule.runOnIdle { assertEquals(card.hanzi, result) }
    }

    @Test fun componentAssemblyHidesTheAnswerAndExplainsChosenComponents() {
        val word = HanziCard(2,"明","míng","светлый")
        val parts = mapOf("明" to HanziParts("明","日","⿰日月","bright"))
        val generated = componentAssemblyQuestion(word,parts)!!
        assertEquals("светлый\nmíng",generated.question)
        val task = SentenceOrderTask(listOf("日","月"),setOf(0,1),listOf("0|日","1|月","x0|木"),"⿰日月")
        val question = generated.copy(sentenceOrderTask=task,orderingTokens=task.tokens)
        val vocabulary = listOf(HanziCard(3,"日","rì","солнце"),HanziCard(4,"木","mù","дерево"))
        rule.setContent { MaterialTheme { Column(Modifier.fillMaxSize()) {
            var slots by remember { mutableStateOf(SentenceSlots()) }
            var checked by remember { mutableStateOf<String?>(null) }
            ExerciseAnswerBody(question,checked,slots,{ slots=it },{ checked=it },{},false,componentVocabulary=vocabulary)
            ExerciseAssemblyFooter(question,checked,slots,{ slots=it }) { checked=it }
        } } }
        rule.onNodeWithTag("training.question").assertTextEquals("светлый")
        rule.onNodeWithTag("training.component.pinyin").assertTextEquals("míng")
        rule.onNodeWithTag("training.component.word").assertTextEquals("＿")
        rule.onNodeWithText("明").assertDoesNotExist()
        rule.onNodeWithTag("training.order.token.0").performScrollTo().performClick()
        val hintTag = hasTestTag("training.component.hint")
        val hint = hintTag or hasAnyAncestor(hintTag)
        val sun = hint and hasText("солнце", substring = true)
        val tree = hint and hasText("дерево", substring = true)
        val moon = hint and hasText("луна", substring = true)
        rule.onNode(sun, useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("training.order.token.x0").performScrollTo().performClick()
        rule.onNode(tree, useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("training.order.check").performClick()
        rule.onNodeWithTag("training.component.correctKeys").assertTextContains("日 月", substring = true)
        rule.onNode(sun, useUnmergedTree = true).assertExists()
        rule.onNode(moon, useUnmergedTree = true).assertExists()
        rule.onNode(tree, useUnmergedTree = true).assertDoesNotExist()
    }
}
