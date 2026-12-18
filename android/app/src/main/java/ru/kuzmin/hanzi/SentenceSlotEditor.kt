package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.training.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentenceSlotEditor(task: SentenceOrderTask, state: SentenceSlots, onChange: (SentenceSlots) -> Unit,
    pronounce: (String) -> Unit, speakFixedWords: Boolean, editable: Boolean = true) {
    val separators = sentenceOrderSeparators(task.sourceText, task.words)
    FlowRow(Modifier.fillMaxWidth().testTag(if (editable) "training.order.template" else "training.order.template.locked"), horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        task.words.forEachIndexed { index, word ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (separators[index].isNotEmpty()) Text(separators[index], fontSize = 22.sp)
                if (index in task.missingIndices) FilterChip(selected = state.active == index,
                    onClick = { onChange(state.select(index, task)) },
                    enabled = editable,
                    modifier = Modifier.testTag("training.order.slot.$index"),
                    label = { Text(state.placed[index]?.substringAfter('|') ?: "[_]", fontSize = 22.sp) })
                else if (speakFixedWords) SuggestionChip(onClick = { pronounce(word) },
                    modifier = Modifier.testTag("training.order.fixed.$index"),
                    colors = SuggestionChipDefaults.suggestionChipColors(containerColor = Color(0xFFD7EDDF)),
                    label = { Text(word, fontSize = 22.sp) })
                else Text(word, fontSize = 22.sp)
            }
        }
        if (separators.last().isNotEmpty()) Text(separators.last(), fontSize = 22.sp)
    }
}
