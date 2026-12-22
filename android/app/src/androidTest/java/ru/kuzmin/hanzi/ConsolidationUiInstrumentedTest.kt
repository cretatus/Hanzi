package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class ConsolidationUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun weakestExerciseIsFollowedByUnfinishedWritingAndRestoresAfterReopening() {
        val target=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=File(target.cacheDir,"consolidation-ui-${System.nanoTime()}").apply { mkdirs() }
        val context=object:ContextWrapper(target) { override fun getDatabasePath(name:String)=File(directory,name) }
        val db=HanziDatabase(context)
        try {
            val set=db.createSet("Consolidation UI","")
            val id=db.addCard(set,"木木","mumu","дерево","")
            db.recordAnswer(id,false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name)
            db.saveScheduledCards(listOf(ScheduledCard(id,CardStatus.LEARNING,cycleCorrect=3,cleanCycles=3,
                consolidationStep=1,reviewFirstPending=true,learningOrigin=LearningOrigin.REVIEW,reviewIntervalMillis=4000)))
            fun open() {
                val cards=db.getCards(set);val states=db.getScheduledCards(set)
                rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
                    Training(cards,states,7,null,set,"Consolidation UI",LocalTrainingMode.WORDS,false,emptyList(),PhraseVocabulary(),
                        SchedulerConfig(workingStackSize=1),3,false,"ru",db,SystemTrainingClock,{},{})
                } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.mastery",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            }
            open()
            rule.onNodeWithTag("exercise.status").performClick()
            rule.onNodeWithTag("exercise.progress.details").assertTextContains("худший тип упражнения",substring=true)
            rule.onNodeWithText("Закрыть").performClick()
            rule.onNodeWithTag("training.mastery",useUnmergedTree=true).assertTextContains("/", substring=true)
            val before=db.cachedCardMastery(id)
            rule.onNodeWithText("дерево").performClick()
            rule.waitUntil(20_000) {
                rule.onAllNodesWithText("${before.earned+1}/${before.total}").fetchSemanticsNodes().isNotEmpty()
            }
            // The preview changes before Next persists the answer.
            assertEquals(before,db.cachedCardMastery(id))
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getScheduledCardsByIds(listOf(id)).single().consolidationStep==2 }
            rule.waitUntil(20_000) { rule.onAllNodesWithText("Осталось дорисовать: 1 черту").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Осталось дорисовать: 1 черту").assertExists()
            assertEquals(CardStatus.LEARNING,db.getScheduledCardsByIds(listOf(id)).single().status)
            rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle()
            open()
            rule.onNodeWithTag("exercise.status").performClick()
            rule.onNodeWithTag("exercise.progress.details").assertTextContains("незавершённое освоение",substring=true)
            rule.onNodeWithText("Закрыть").performClick()
            rule.onNodeWithText("Осталось дорисовать: 1 черту").assertExists()
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} };rule.waitForIdle()
            db.close();directory.deleteRecursively()
        }
    }
}
