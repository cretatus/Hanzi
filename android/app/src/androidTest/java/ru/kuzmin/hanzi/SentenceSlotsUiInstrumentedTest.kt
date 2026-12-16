package ru.kuzmin.hanzi

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class SentenceSlotsUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun writingAudioCanReplayAndRepeatedCharacterStartsWithAnEmptyCanvas() {
        val char=WritingCharacter("甲",listOf("M 0 0 L 10 10 Z"),listOf(listOf(Offset(0f,0f),Offset(10f,10f))))
        val q=TrainingQuestion(HanziCard(1,"甲乙","jiǎyǐ","первое и второе"),ExerciseType.WRITE_HANZI,"","甲乙",emptyList(),
            writingPromptSource=WritingPromptSource.AUDIO,writingHanzi="甲",writingCharacterTotal=2)
        var revision by mutableLongStateOf(0)
        val spoken=mutableListOf<String>()
        val credits=mutableListOf<Int>()
        rule.runOnUiThread { rule.activity.setContent { HanziTheme { Column {
            StudyWritingExercise(q,char,revision,true,{ spoken+=it },onCompleted={ credits+=it })
        } } } }
        rule.onNodeWithTag("study.writing.replay").performClick()
        rule.runOnIdle { assertEquals(listOf("甲乙"),spoken) }
        rule.onNodeWithText("Пропустить").performClick().assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(-2),credits); revision++ }
        rule.onNodeWithText("Пропустить").assertIsDisplayed()
        rule.onNodeWithText("Подсказать").assertIsDisplayed()
    }
    @Test fun slotsToggleReleaseTokensAndUndoLastInsertionWithoutChangingEarlierPositions() {
        val task=SentenceOrderTask(listOf("我","想","喝","茶"),setOf(0,1,2,3),listOf("0|我","1|想","2|喝","3|茶"),"我想喝茶。")
        var state by mutableStateOf(SentenceSlots())
        val q=TrainingQuestion(HanziCard(1,"我","wǒ","я"),ExerciseType.SENTENCE_ORDER,"Я хочу пить чай","我想喝茶",emptyList(),
            orderingTokens=task.tokens,orderingAnswerSize=task.answerSize,sentenceOrderTask=task)
        rule.runOnUiThread { rule.activity.setContent { HanziTheme { Column {
            SentenceAssemblyContent(q,state,null,{ state=it },{})
            OutlinedButton(onClick={ state=state.undo() },modifier=Modifier.testTag("undo")) { Text("Убрать последнее") }
        } } } }
        rule.onNodeWithTag("training.order.slot.3").performClick().assertIsSelected()
        rule.onNodeWithTag("training.order.token.3").performClick().assertDoesNotExist()
        rule.onNodeWithTag("training.order.slot.1").performClick()
        rule.onNodeWithTag("training.order.token.1").performClick()
        rule.onNodeWithTag("undo").performClick()
        rule.runOnIdle { assertEquals(mapOf(3 to "3|茶"),state.placed) }
        rule.onNodeWithTag("training.order.slot.3").performClick().assertIsSelected()
        rule.onNodeWithTag("training.order.token.3").assertIsEnabled()
        rule.onNodeWithTag("training.order.slot.3").performClick().assertIsNotSelected()
        rule.onNodeWithTag("training.order.token.0").performClick()
        rule.runOnIdle { assertEquals("0|我",state.placed[0]) }
        val result=sentenceOrderAnswerText(listOf("0|我","2|喝","1|想","3|茶"),task.correctTokens,"我想喝茶",task.sourceText)
        assertFalse(result.text.contains('|'))
        assertEquals("我喝想茶。",result.text)
    }
}
