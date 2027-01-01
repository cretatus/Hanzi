package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ExerciseHeaderUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun checkedAnswersPersistBeforeNextAndNextDoesNotCreditAgain() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"daily-preview-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) })
        try {
            val set=db.createSet("Preview","")
            val id=db.addCard(set,"龘","dá","дракон","")
            val state=ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=3,learningOrigin=LearningOrigin.NEW)
            db.saveScheduledCards(listOf(state))
            fun openQuestion() {
                val cards = db.getCards(set)
                val schedule = db.getScheduledCardsByIds(listOf(id))
                db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,listOf(id),0,activeCardIds=listOf(id)))
                rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
                    var inTraining by remember { mutableStateOf(true) }
                    if (inTraining) Training(cards,schedule,1,null,null,null,LocalTrainingMode.WORDS,false,emptyList(),PhraseVocabulary(),
                        SchedulerConfig(workingStackSize=1),3,false,"ru",db,SystemTrainingClock,{ inTraining = false }, {})
                    else Text("Вышли из обучения")
                } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.answer.correct").fetchSemanticsNodes().isNotEmpty() }
            }
            openQuestion()
            rule.onNodeWithTag("training.answer.correct").performClick()
            rule.waitUntil(20_000) {
                rule.onAllNodes(hasTestTag("training.next") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(4, db.getScheduledCardsByIds(listOf(id)).single().cycleCorrect)
            assertEquals(1, db.recentCardExercises(id).size)
            rule.waitUntil(20_000) {
                rule.onAllNodes(hasTestTag("training.wordCycleCounter") and hasText("4"), useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("training.next").performClick()
            rule.waitForIdle()
            assertEquals(4, db.getScheduledCardsByIds(listOf(id)).single().cycleCorrect)
            assertEquals(1, db.recentCardExercises(id).size)

            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            openQuestion()
            rule.onNodeWithTag("training.answer.correct").performClick()
            rule.onNodeWithTag("training.back").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Вышли из обучения").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(CardStatus.REVIEW_WAITING, db.getScheduledCardsByIds(listOf(id)).single().status)
            assertEquals(2, db.recentCardExercises(id).size)
        } finally { rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle();db.close();dir.deleteRecursively() }
    }
    @Test fun cardStatusShowsExerciseResultsStrokesAndExpandableLinkedPhrases() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"mastery-details-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) })
        try {
            val set=db.createSet("Фразы урока","")
            val card=db.addCard(set,"木木","mumu","дерево","")
            val known = listOf("很好", "很大").map { db.addCard(set,it,"test","test","") }
            db.saveScheduledCards((known + card).map { ScheduledCard(it,CardStatus.LEARNING,totalPresentations=1) })
            db.configureConsolidation(set,1,false)
            fun phrase(number:Int,content:String,translation:String)=db.savePhrase(DictionaryPhrase(setId=set,textKey="details",
                number=number,content=content,pinyin="",translation=translation,construction="",
                exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)),listOf(card))
            val passed=phrase(1,"木木很好。","Хорошее дерево")
            val failed=phrase(2,"木木很大。","Большое дерево")
            val unavailable=phrase(3,"木木龘。","Недоступная фраза")
            db.recordSentenceOrderAnswer(passed,true,fullAssembly=true)
            db.recordSentenceOrderAnswer(failed,false,fullAssembly=false)
            val mastery=CardMastery(2,8,emptySet(),exerciseResults=mapOf(
                ExerciseType.HANZI_TO_TRANSLATION to true,ExerciseType.HANZI_TO_PINYIN to false,
                ExerciseType.WRITE_HANZI to null),strokePoints=2,strokeTotal=4)
            val request=MasteryDetailsRequest(db,card,mastery,null)
            rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
                ExerciseHeader({},ExercisePanels(ProgressPanel("2/8","Статус","Освоение: 2 / 8",mastery=request),
                    ProgressPanel("0+0","Сегодня",""))) { }
            } } }
            rule.onNodeWithTag("exercise.status").performClick()
            rule.onNodeWithTag("mastery.result.HANZI_TO_TRANSLATION").assertTextEquals("✓")
            rule.onNodeWithTag("mastery.result.HANZI_TO_PINYIN").assertTextEquals("✕")
            rule.onNodeWithTag("mastery.strokes").assertTextEquals("2/4")
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("mastery.phrases.count").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("mastery.phrases.count").assertTextEquals("1/2")
            rule.onNodeWithTag("mastery.phrases.expand").performScrollTo().performClick()
            rule.onNodeWithTag("mastery.phrase.$passed").performScrollTo().assertExists()
            rule.onAllNodesWithText("Фразы урока").assertCountEquals(2)
            rule.onNodeWithText("木木很好。").assertExists()
            rule.onNodeWithText("Хорошее дерево").assertExists()
            rule.onNodeWithTag("mastery.phrase.result.$passed").assertTextEquals("✓")
            rule.onNodeWithTag("mastery.phrase.$failed").performScrollTo().assertExists()
            rule.onNodeWithTag("mastery.phrase.result.$failed").assertTextEquals("✕")
            rule.onNodeWithTag("mastery.phrase.$unavailable").assertDoesNotExist()
            rule.onNodeWithTag("mastery.phrases.expand").performScrollTo().performClick()
            rule.onNodeWithTag("mastery.phrase.$passed").assertDoesNotExist()
        } finally { rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle();db.close();dir.deleteRecursively() }
    }

    @Test fun compactHeaderFitsWithFourControlsAndLivePanelDetails() {
        var answered by mutableStateOf(false)
        rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.4f)) {
                Box(Modifier.width(320.dp)) {
                    ExerciseHeader({},ExercisePanels(ProgressPanel(if(answered) "14/26" else "13/26","Карточка",if(answered) "Серия: 4" else "Серия: 3"),
                        ProgressPanel(if(answered) "9999/9999" else "167/200","Сегодня","Норма выполнена"))) {
                        for(i in (if(answered) 0 else 1)..3) {
                            TextButton(onClick={ answered=true },modifier=Modifier.size(34.dp).testTag("control.$i"),contentPadding=PaddingValues(0.dp)) { Text("$i") }
                        }
                    }
                }
            }
        } } }
        val header=rule.onNodeWithTag("exercise.header").fetchSemanticsNode().boundsInRoot
        val before=listOf("exercise.status","exercise.series").associateWith { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        assertTrue(before.getValue("exercise.status").width<before.getValue("exercise.series").width)
        listOf("training.back","exercise.status","exercise.series","control.1","control.2","control.3").forEach { tag ->
            val bounds=rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag: $bounds in $header",bounds.left>=header.left && bounds.right<=header.right+1 && bounds.top>=header.top && bounds.bottom<=header.bottom+1)
        }
        rule.onNodeWithTag("exercise.status").performClick()
        rule.onNodeWithTag("exercise.progress.details").assertTextEquals("Серия: 3")
        rule.onNodeWithText("Закрыть").performClick()
        rule.onNodeWithTag("control.1").performClick()
        rule.onNodeWithTag("exercise.status").assertTextEquals("14/26")
        before.forEach { (tag,bounds) ->
            assertEquals(bounds,rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot)
            val layouts=mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val result=layouts.single()
            assertFalse("$tag must fit completely: text=${result.layoutInput.text}, size=${result.size}, "+
                "width=${result.didOverflowWidth}, height=${result.didOverflowHeight}, style=${result.layoutInput.style}",result.hasVisualOverflow)
            if(tag=="exercise.series") assertEquals(2,layouts.single().lineCount)
        }
        rule.onNodeWithTag("exercise.status").performClick()
        rule.onNodeWithTag("exercise.progress.details").assertTextEquals("Серия: 4")
    }

    @Test fun phrasePanelsAdvanceBeforeNextAndFullAssemblyCountsAsLearned() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(target.cacheDir,"phrase-header-${System.nanoTime()}").apply { mkdirs() }
        val db=HanziDatabase(object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(dir,name) })
        try {
            val set=db.createSet("Phrase header","")
            val words=listOf("甲甲","乙乙","丙丙","丁丁","戊戊","己己")
            val ids=words.mapIndexed { i,w -> db.addCard(set,w,"test$i","перевод$i","") }
            db.saveScheduledCards(ids.map { ScheduledCard(it,CardStatus.REVIEW_WAITING,nextReviewAt=System.currentTimeMillis()+86400000) })
            val phrase=db.savePhrase(DictionaryPhrase(setId=set,textKey="header",number=1,content=words.joinToString("")+"。",
                pinyin="",translation="Перевод фразы",construction="",exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER)),ids)
            rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
                Training(db.getCards(set),db.getScheduledCards(set),1,null,set,"Phrase header",LocalTrainingMode.NEW_PHRASES,true,
                    db.getPhrases(set),PhraseVocabulary(words),SchedulerConfig(),3,false,"ru",db,SystemTrainingClock,{},{},matchWordsAfterPhrase=false)
            } } }
            fun panel(tag:String,text:String) {
                rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag(tag) and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
            }
            fun answer() {
                val tokens=rule.onAllNodes(SemanticsMatcher("tokens") { it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.order.token.") })
                    .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }.filterNot { it.substringAfterLast('.').startsWith("x") }
                    .sortedBy { it.substringAfterLast('.').toInt() }
                tokens.forEach { rule.onNodeWithTag(it).performScrollTo().performClick() }
                rule.onNodeWithTag("training.order.check").performClick()
            }
            panel("exercise.status","1/6");panel("exercise.series","0/1")
            answer();panel("exercise.status","2/6");panel("exercise.series","0/1")
            assertFalse(phrase in db.getFullAssemblyPhraseIds())
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("training.order.check") and isNotEnabled()).fetchSemanticsNodes().isNotEmpty() }
            answer();panel("exercise.status","6/6")
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("training.order.check") and isNotEnabled()).fetchSemanticsNodes().isNotEmpty() }
            panel("exercise.status","6/6")
            answer();panel("exercise.status","7/6");panel("exercise.series","1/1")
            assertFalse(phrase in db.getFullAssemblyPhraseIds()) // Pending result; Next has not persisted it yet.
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle();db.close();dir.deleteRecursively()
        }
    }
}
