package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class SentenceSlotsUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun swipeMovesAWholeGroupTowardsTheGapAndKeepsPunctuation() {
        val words=listOf("我们","你们","他们","今天","明天","昨天","每天")
        val task=SentenceOrderTask(words,words.indices.toSet(),words.mapIndexed { i,w -> "$i|$w" },
            "我们，你们他们今天明天昨天每天。")
        var state by mutableStateOf(SentenceSlots(mapOf(0 to "0|我们",2 to "2|他们",3 to "3|今天",
            4 to "4|明天",6 to "6|每天"),listOf(0,2,3,4,6)))
        rule.runOnUiThread { rule.activity.setContent { HanziTheme {
            SentenceSlotEditor(task,state,{ state=it },{},false)
        } } }
        rule.onNodeWithTag("training.order.slot.3").performTouchInput { swipeLeft() }
        rule.runOnIdle {
            assertEquals("2|他们",state.placed[1]);assertEquals("3|今天",state.placed[2])
            assertFalse(3 in state.placed);assertEquals(3,state.active)
        }
        rule.onNodeWithTag("training.order.separator.1",useUnmergedTree=true).assertTextEquals("，")
        rule.onNodeWithTag("training.order.separator.7",useUnmergedTree=true).assertTextEquals("。")
        templateAndPlacedTokensSurviveDataRefreshBeforeCheck()
    }

    private fun templateAndPlacedTokensSurviveDataRefreshBeforeCheck() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"template-refresh-${System.nanoTime()}").apply { mkdirs() }
        val context=object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) }
        val db=HanziDatabase(context)
        try {
            val set=db.createSet("Stable template","")
            val words=listOf("我","想","喝","一","杯","热","茶","你","呢")
            val ids=words.mapIndexed { i,w -> db.addCard(set,w,"reading$i","слово$i","") }
            val states=db.getScheduledCardsByIds(ids).map { it.copy(status=CardStatus.LEARNING) }
            db.saveScheduledCards(states)
            db.savePhrase(DictionaryPhrase(setId=set,textKey="stable",number=1,content="我想喝一杯热茶，你呢？",
                pinyin="",translation="Я хочу выпить горячего чаю, а ты?",construction="",
                exerciseData=mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("","",orderingTokens=words))),ids)
            db.saveTrainingSession(TrainingSession(ExerciseType.SENTENCE_ORDER,listOf(ids.first()),0,activeCardIds=ids))
            var cards by mutableStateOf(db.getCardsByIds(ids))
            rule.runOnUiThread { rule.activity.setContent { HanziTheme {
                Training(cards,states,1,null,null,null,LocalTrainingMode.WORDS,false,emptyList(),PhraseVocabulary(),
                    SchedulerConfig(workingStackSize=ids.size),3,false,"ru",db,SystemTrainingClock,{}, {},
                    includeUserPhrasesInMainTraining=true)
            } } }
            fun tags(prefix:String)=rule.onAllNodes(SemanticsMatcher(prefix) {
                it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith(prefix)
            }).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
            fun slots()=tags("training.order.slot.").sorted()
            fun slotText()=slots().associateWith { tag ->
                rule.onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Text) { emptyList() }
                    .joinToString(" ") { it.text }
            }
            rule.waitUntil(20_000) { slots().size==3 }
            val mask=slots()
            val positions=mask.map { it.substringAfterLast('.').toInt() }.sorted()
            positions.take(2).forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.slot.${positions.first()}").performTouchInput { swipeRight() }
            val placed=slotText()
            val tokens=tags("training.order.token.")
            rule.onNodeWithTag("training.order.check").assertIsNotEnabled()
            repeat(3) { revision ->
                // Emulate an asynchronous vocabulary refresh while the learner is moving words.
                rule.runOnIdle { cards=cards.map { it.copy(note="refresh-$revision") } }
                rule.waitForIdle()
                assertEquals(mask,slots())
                assertEquals(placed,slotText())
                assertEquals(tokens,tags("training.order.token."))
                rule.onNodeWithTag("training.order.check").assertIsNotEnabled()
            }
            tokens.forEach { rule.onNodeWithTag(it).performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.check").assertIsEnabled()
            rule.onNodeWithTag("training.order.undo").performClick()
            rule.onNodeWithTag("training.order.check").assertIsNotEnabled()
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle()
            db.close();dir.deleteRecursively()
        }
    }
    @Test fun writingAudioCanReplayAndRepeatedCharacterStartsWithAnEmptyCanvas() {
        val char=WritingCharacter("甲",listOf("M 0 0 L 10 10 Z"),listOf(listOf(Offset(0f,0f),Offset(10f,10f))))
        val q=TrainingQuestion(HanziCard(1,"甲乙","jiǎyǐ","первое и второе"),ExerciseType.WRITE_HANZI,"","甲乙",emptyList(),
            writingPromptSource=WritingPromptSource.AUDIO,writingHanzi="甲",writingCharacterTotal=2)
        var revision by mutableLongStateOf(0)
        val spoken=mutableListOf<String>()
        val credits=mutableListOf<Int>()
        rule.runOnUiThread { rule.activity.setContent { HanziTheme { Column {
            key(revision) {
                ExerciseAnswerBody(q,null,SentenceSlots(),{},onAnswer={},pronounce={ spoken+=it },
                    soundEnabled=true,writingCharacter=char,onWritingCompleted={ credits+=it })
            }
        } } } }
        rule.onNodeWithTag("training.prompt.replay").performClick()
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

    @Test fun phraseChipsShareSlotHeightRemoveByTapAndDoNotDuplicateAfterAnswer() {
        val words=listOf("我","想","喝","茶")
        val task=SentenceOrderTask(words,setOf(1,3),listOf("1|想","3|茶"),"我想喝茶")
        val phrase=DictionaryPhrase(setId=1,textKey="phrase-chips",number=1,content="我想喝茶",
            pinyin="",translation="Я хочу пить чай",construction="",linkedCardIds=listOf(1L))
        val q=TrainingQuestion(HanziCard(1,"我想喝茶","wǒ xiǎng hē chá","Я хочу пить чай"),ExerciseType.SENTENCE_ORDER,
            "Я хочу пить чай","我想喝茶",emptyList(),phrase=phrase,orderingTokens=task.tokens,
            orderingAnswerSize=task.answerSize,sentenceOrderTask=task)
        val display=PhraseWordDisplay(words,words.mapIndexed { i,w -> w to PhraseWordInfo("p",PhraseWordStatus.LEARNING,101L+i) }.toMap())
        var state by mutableStateOf(SentenceSlots())
        var checked by mutableStateOf<String?>(null)
        var openedCard by mutableStateOf<Long?>(null)
        rule.runOnUiThread { rule.activity.setContent { HanziTheme { Column {
            SentenceAssemblyContent(q,state,checked,{ state=it },{},phraseWords=display,onCardInfo={ openedCard=it })
            ExerciseAssemblyFooter(q,checked,state,{ state=it }) { answer -> checked=answer }
        } } } }
        val slotBounds=rule.onNodeWithTag("training.order.slot.1").fetchSemanticsNode().boundsInRoot
        val poolBounds=rule.onNodeWithTag("training.order.token.1").fetchSemanticsNode().boundsInRoot
        val fixedBounds=rule.onNodeWithTag("training.order.fixed.0").fetchSemanticsNode().boundsInRoot
        assertEquals(slotBounds.height,poolBounds.height,2f)
        assertEquals(slotBounds.height,fixedBounds.height,2f)
        assertEquals(slotBounds.center.y,fixedBounds.center.y,2f)
        rule.onAllNodesWithText("×").assertCountEquals(0)
        rule.onNodeWithTag("training.order.token.1").performClick()
        rule.runOnIdle { assertEquals("1|想",state.placed[1]) }
        val placedBounds=rule.onNodeWithTag("training.order.slot.1").fetchSemanticsNode().boundsInRoot
        val siblingSlotBounds=rule.onNodeWithTag("training.order.slot.3").fetchSemanticsNode().boundsInRoot
        assertEquals(siblingSlotBounds.height,placedBounds.height,2f)
        assertEquals(siblingSlotBounds.center.y,placedBounds.center.y,2f)
        rule.onNodeWithTag("training.order.slot.1").performClick()
        rule.runOnIdle { assertTrue(state.placed.isEmpty()) }
        rule.onNodeWithTag("training.order.token.1").performClick()
        rule.onNodeWithTag("training.order.token.3").performClick()
        rule.onNodeWithTag("training.order.check").performClick()
        rule.runOnIdle { assertNotNull(checked) }
        rule.onAllNodesWithTag("training.order.token.1").assertCountEquals(0)
        rule.onAllNodesWithTag("training.order.token.3").assertCountEquals(0)
        rule.onAllNodesWithText("Заполните пропуски, нажимая на слова").assertCountEquals(0)
        rule.onNodeWithTag("training.order.template.locked").assertExists()
        rule.onNodeWithTag("training.order.fixed.0").performClick()
        rule.runOnIdle { assertEquals(101L, openedCard) }
        rule.onNodeWithTag("training.order.slot.1").performClick()
        rule.runOnIdle { assertEquals(102L, openedCard); assertEquals("1|想", state.placed[1]) }
    }
}
