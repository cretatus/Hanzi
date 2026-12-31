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
            ExerciseAnswerBody(question,null,slots,{ slots=it },{},{},false,componentVocabulary=vocabulary)
        } } }
        rule.onNodeWithTag("training.question").assertTextEquals("светлый")
        rule.onNodeWithTag("training.component.pinyin").assertTextEquals("míng")
        rule.onNodeWithTag("training.component.word").assertTextEquals("＿")
        rule.onNodeWithText("明").assertDoesNotExist()
        rule.onNodeWithTag("training.order.token.0").performScrollTo().performClick()
        rule.onNodeWithTag("training.component.hint").performScrollTo()
        rule.onNodeWithText("rì").assertExists()
        rule.onNodeWithText("солнце",substring=true).assertExists()
        rule.onNodeWithTag("training.order.token.x0").performScrollTo().performClick()
        rule.onNodeWithTag("training.component.hint").performScrollTo()
        rule.onNodeWithText("mù").assertExists()
        rule.onNodeWithText("дерево",substring=true).assertExists()
        rule.onNodeWithTag("training.order.slot.0").performScrollTo().performClick()
        rule.onNodeWithTag("training.component.hint").performScrollTo()
        rule.onNodeWithText("rì").assertExists()
    }
}
