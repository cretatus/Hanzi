package ru.kuzmin.hanzi

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class StudyShareUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun applySavesShareReturnsHomeAndReopeningShowsSavedValue() {
        val db=HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val previous=db.getTrainingSettings()
        try {
            db.saveTrainingSettings(TrainingSettings(0,20,autoPronounce=false,studyShare=0.5))
            rule.activityRule.scenario.recreate()
            rule.waitForIdle()
            for(percent in listOf(0f,35f)) {
                rule.onNodeWithTag("home.learningMode").performClick()
                rule.onNodeWithTag("mode.studyShare").performScrollTo()
                    .performSemanticsAction(SemanticsActions.SetProgress) { it(percent) }
                rule.onNodeWithTag("mode.apply").performScrollTo().performClick()
                rule.onNodeWithTag("home.header").assertIsDisplayed()
                rule.onNodeWithTag("exercise.header").assertDoesNotExist()
                assertEquals(percent/100.0,db.getTrainingSettings()!!.studyShare,0.00001)
                rule.onNodeWithTag("home.learningMode").performClick()
                rule.onNodeWithTag("mode.studyShare").performScrollTo()
                assertEquals(percent,rule.onNodeWithTag("mode.studyShare").fetchSemanticsNode()
                    .config[SemanticsProperties.ProgressBarRangeInfo].current,0.001f)
                rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            }
        } finally {
            if(previous==null) db.writableDatabase.delete("training_settings",null,null) else db.saveTrainingSettings(previous)
            db.close()
        }
    }
}
