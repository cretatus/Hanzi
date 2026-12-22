package ru.kuzmin.hanzi

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule

internal fun ComposeContentTestRule.awaitExerciseSeries(text: String,substring: Boolean=false) {
    waitUntil(20_000) { onAllNodes(hasTestTag("exercise.series") and hasText(text,substring=substring)).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag("exercise.series").assertTextContains(text,substring=substring)
}
