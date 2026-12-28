package ru.kuzmin.hanzi

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class SequentialPhraseUiInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    @Test fun wrongChoiceCanBeRetriedAndTranslationsAppearAfterSuccess() {
        val first = HanziCard(1,"我","wǒ","я")
        val second = HanziCard(2,"你","nǐ","ты")
        val third = HanziCard(3,"他","tā","он")
        val question = TrainingQuestion(first,ExerciseType.SENTENCE_STEPS,"Я и ты","我你",emptyList(),
            sequentialSteps=listOf(SequentialPhraseStep(first,listOf(first,second,third)),SequentialPhraseStep(second,listOf(second,first,third))))
        val attempts = mutableListOf<Pair<Long,Long>>()
        val spoken = mutableListOf<String>()
        var finished = false
        rule.setContent { MaterialTheme {
            val navigation = remember(question) { SequentialPhraseNavigation() }
            Column(Modifier.fillMaxSize()) {
                SequentialPhraseContent(question, { spoken+=it }, { target, selected ->
                    attempts += target.id to selected.id; true
                }, modifier = Modifier.weight(1f).fillMaxWidth(), navigation = navigation)
                if (navigation.solved.value && !navigation.finished.value) {
                    Button(onClick = { finished = navigation.next(question.sequentialSteps.lastIndex) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sentence.steps.next")) { Text("Далее") }
                }
            }
        } }
        rule.onNodeWithTag("sentence.steps.translation").assertDoesNotExist()
        rule.onNodeWithTag("sentence.steps.option.2").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Неверно. Попробуйте ещё раз.").assertExists()
        rule.onNodeWithTag("sentence.steps.option.2").assertIsNotEnabled()
        rule.onNodeWithText("nǐ · ты").assertExists()
        rule.onNodeWithText("wǒ · я").assertDoesNotExist()
        rule.onNodeWithText("tā · он").assertDoesNotExist()
        rule.onNodeWithTag("sentence.steps.option.2").performTouchInput { click() }
        rule.runOnIdle { assertEquals(1,attempts.size) }
        rule.onNodeWithTag("sentence.steps.option.3").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("sentence.steps.option.3").assertIsNotEnabled()
        rule.onNodeWithText("tā · он").assertExists()
        rule.onNodeWithTag("sentence.steps.option.1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("wǒ · я").assertExists()
        rule.onNodeWithText("nǐ · ты").assertExists()
        rule.onNodeWithTag("sentence.steps.built.0").assertExists()
        rule.onNodeWithTag("sentence.steps.translation").assertDoesNotExist()
        rule.onNodeWithTag("sentence.steps.next").performClick()
        rule.onNodeWithTag("sentence.steps.option.2").assertIsEnabled()
        rule.onNodeWithTag("sentence.steps.option.2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("sentence.steps.translation").assertDoesNotExist()
        rule.onNodeWithText("wǒ · я").assertExists()
        rule.onNodeWithText("nǐ · ты").assertExists()
        rule.onNodeWithTag("sentence.steps.next").performClick()
        assertTrue(finished)
        rule.onNodeWithTag("sentence.steps.translation").assertExists()
        rule.onNodeWithTag("sentence.steps.option.1").assertDoesNotExist()
        rule.onNodeWithTag("sentence.steps.option.2").assertDoesNotExist()
        assertEquals(listOf(1L to 2L,1L to 3L,1L to 1L,2L to 2L),attempts)
        assertEquals(listOf("你","他","我","你"),spoken)
    }
}
