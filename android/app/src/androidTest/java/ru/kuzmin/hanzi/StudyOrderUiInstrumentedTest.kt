package ru.kuzmin.hanzi

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.StudyDictionary

class StudyOrderUiInstrumentedTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    @Test fun arrowsReorderAndVerticalSwipesScrollWithoutChangingOrder() {
        var order by mutableStateOf(listOf(StudyDictionary(1,"HSK-1"),StudyDictionary(2,"HSK-2"),StudyDictionary(3,"Домашка")))
        val scroll=androidx.compose.foundation.ScrollState(0)
        rule.runOnUiThread { rule.activity.setContent { MaterialTheme {
            Column(Modifier.fillMaxWidth().height(220.dp).verticalScroll(scroll)) {
                StudyOrderEditor(order,true) { order=it }
                Spacer(Modifier.height(800.dp))
            }
        } } }
        rule.onNodeWithTag("mode.studyOrder.2").performClick().assertIsNotSelected()
        rule.onNodeWithTag("mode.studyOrder.up.1").assertIsNotEnabled()
        rule.onNodeWithTag("mode.studyOrder.down.3").assertIsNotEnabled()
        rule.onNodeWithTag("mode.studyOrder.up.3").performClick()
        rule.runOnIdle { assertEquals(listOf(1L,3L,2L),order.map { it.setId }) }
        rule.onNodeWithTag("mode.studyOrder.2").assertIsNotSelected()
        rule.onNodeWithTag("mode.studyOrder.down.3").performClick()
        rule.runOnIdle { assertEquals(listOf(1L,2L,3L),order.map { it.setId }) }
        rule.onNodeWithTag("mode.studyOrder.2").assertIsNotSelected().performClick().assertIsSelected()
        rule.onNodeWithTag("mode.studyOrder.2").performTouchInput { swipeUp(durationMillis=300) }
        rule.runOnIdle {
            assertTrue(scroll.value>0)
            assertEquals(listOf(1L,2L,3L),order.map { it.setId })
            assertTrue(order.all { it.enabled })
        }
    }
}
