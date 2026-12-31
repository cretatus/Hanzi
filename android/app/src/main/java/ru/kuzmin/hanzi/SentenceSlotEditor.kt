package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.training.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentenceSlotEditor(task: SentenceOrderTask, state: SentenceSlots, onChange: (SentenceSlots) -> Unit,
    pronounce: (String) -> Unit, speakFixedWords: Boolean, editable: Boolean = true,
    phraseWords: PhraseWordDisplay? = null, onCardInfo: ((Long) -> Unit)? = null) {
    val separators = sentenceOrderSeparators(task.sourceText, task.words)
    val latestState by rememberUpdatedState(state)
    val latestChange by rememberUpdatedState(onChange)
    val swipeDistance = with(LocalDensity.current) { 24.dp.toPx() }
    FlowRow(Modifier.fillMaxWidth().testTag(if (editable) "training.order.template" else "training.order.template.locked"), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if(separators.first().isNotEmpty()) Text(separators.first(),fontSize=22.sp,
            modifier=Modifier.testTag("training.order.separator.0"))
        task.words.forEachIndexed { index, word ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index in task.missingIndices) {
                    val placed = state.placed[index]?.substringAfter('|')
                    val slotModifier = Modifier.testTag("training.order.slot.$index").then(
                        if(editable && index in state.placed) Modifier.pointerInput(task,index,swipeDistance) {
                            var distance = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { distance = 0f },
                                onHorizontalDrag = { change, amount -> change.consume(); distance += amount },
                                onDragEnd = {
                                    if(kotlin.math.abs(distance) >= swipeDistance) {
                                        latestChange(latestState.shift(index,if(distance < 0) -1 else 1,task))
                                    }
                                },
                            )
                        } else Modifier)
                    if (phraseWords != null && placed != null) {
                        val follows = index == 0 && placed == task.words.first() || index > 0 &&
                            task.words.zipWithNext().any { (previous, next) ->
                                next == placed && previous == if (index - 1 in task.missingIndices)
                                    state.placed[index - 1]?.substringAfter('|') else task.words[index - 1]
                            }
                        val placedCardId = phraseWords.info[placed]?.cardId
                        PhraseWordChip(placed, phraseWords.info[placed], pronounce, slotModifier,
                            onRemove = if (editable) ({ onChange(state.select(index, task)) }) else null,
                            correctPosition = true.takeIf { !editable && placed == word }, bold = !editable && follows,
                            onInfo = if (!editable && onCardInfo != null && placedCardId != null) ({ onCardInfo(placedCardId) }) else null)
                    } else FilterChip(selected = state.active == index,
                        onClick = { onChange(state.select(index, task)) }, enabled = editable,
                        modifier = slotModifier, label = { Text(placed ?: "[_]", fontSize = 22.sp) })
                } else if (phraseWords != null) {
                    val fixedCardId = phraseWords.info[word]?.cardId
                    PhraseWordChip(word, phraseWords.info[word], pronounce,
                        Modifier.testTag("training.order.fixed.$index"),
                        onInfo = if (!editable && onCardInfo != null && fixedCardId != null) ({ onCardInfo(fixedCardId) }) else null)
                }
                else if (speakFixedWords) SuggestionChip(onClick = { pronounce(word) },
                    modifier = Modifier.testTag("training.order.fixed.$index"),
                    colors = SuggestionChipDefaults.suggestionChipColors(containerColor = Color(0xFFD7EDDF)),
                    label = { Text(word, fontSize = 22.sp) })
                else Text(word, fontSize = 22.sp)
                if(separators[index+1].isNotEmpty()) Text(separators[index+1],fontSize=22.sp,
                    modifier=Modifier.testTag("training.order.separator.${index+1}"))
            }
        }
    }
}
