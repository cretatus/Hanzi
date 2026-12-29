package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.exerciseReference
import ru.kuzmin.hanzi.training.translationExerciseAvailable

internal data class MasteryDetailsRequest(
    val db: HanziDatabase,
    val cardId: Long,
    val mastery: CardMastery,
    val preview: MasteryPreview?,
)

private val successColor = Color(0xFF218048)
private val failureColor = Color(0xFFC62828)

@Composable
private fun ResultMark(result: Boolean?, modifier: Modifier = Modifier) {
    Text(when (result) { true -> "✓"; false -> "✕"; null -> "—" }, modifier = modifier,
        color = when (result) { true -> successColor; false -> failureColor; null -> MaterialTheme.colorScheme.onSurfaceVariant })
}

@Composable
internal fun CardMasteryDetailsPanel(request: MasteryDetailsRequest) {
    val phrases by produceState<List<MasteryPhraseDetail>?>(null, request.db, request.cardId, request.preview, request.mastery) {
        value = withContext(Dispatchers.IO) { request.db.masteryPhraseDetails(request.cardId, request.preview) }
    }
    val progress by produceState<Map<ExerciseType,String>>(emptyMap(), request.db, request.cardId, request.preview, request.mastery) {
        value = withContext(Dispatchers.IO) { request.db.masteryExerciseProgress(request.cardId,request.preview) }
    }
    var expanded by remember(request.cardId) { mutableStateOf(false) }
    val mastery = request.mastery
    Spacer(Modifier.height(8.dp))
    Text("Упражнения", style = MaterialTheme.typography.titleSmall)
    Text("✓ — последний ответ верный; ✕ — ошибка; — — нет сохранённого результата.", style = MaterialTheme.typography.bodySmall)
    exerciseReference.forEach { group ->
        Spacer(Modifier.height(8.dp))
        Text(group.title, style = MaterialTheme.typography.titleSmall)
        group.exercises.forEach { type ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("mastery.exercise.${type.name}"),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(type.title, style = MaterialTheme.typography.bodyMedium)
                    val extra = when {
                        type == ExerciseType.WRITE_HANZI && mastery.strokeTotal > 0 -> "Черты: ${mastery.strokePoints}/${mastery.strokeTotal}"
                        else -> progress[type]
                    }
                    if (type !in mastery.exerciseResults) Text("Не входит в текущий план", style = MaterialTheme.typography.bodySmall)
                    else {
                        if (extra != null) Text(extra, style = MaterialTheme.typography.bodySmall,
                            modifier = if (type == ExerciseType.WRITE_HANZI) Modifier.testTag("mastery.strokes") else Modifier)
                        if (mastery.countedTypes != null && type !in mastery.countedTypes)
                            Text("Сейчас не учитывается в освоении", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (type in mastery.exerciseResults) ResultMark(mastery.exerciseResults[type], Modifier.testTag("mastery.result.${type.name}"))
            }
        }
    }
    val items = phrases
    if (items == null) {
        Text("Фразы: …", style = MaterialTheme.typography.bodyMedium)
    } else {
        val completed = items.count { it.completed }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("mastery.phrases.expand"),
                contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (expanded) "−" else "+") }
            Text("Фразы: ", style = MaterialTheme.typography.bodyMedium)
            Text("$completed/${items.size}", color = Color.Black, modifier = Modifier.testTag("mastery.phrases.count"))
            if (items.isNotEmpty() && completed == items.size) ResultMark(true, Modifier.padding(start = 4.dp))
        }
        if (expanded) {
            Text("Фразы, доступные для сборки в текущем режиме обучения.", style = MaterialTheme.typography.bodySmall)
            items.forEach { item ->
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("mastery.phrase.${item.phrase.id}"), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(item.dictionaryName, style = MaterialTheme.typography.labelSmall)
                        Text(item.phrase.content, style = MaterialTheme.typography.bodyMedium)
                        Text(item.phrase.translation, style = MaterialTheme.typography.bodySmall)
                        Text(if (item.completed) "Полная сборка подтверждена" else "Полная сборка не подтверждена",
                            style = MaterialTheme.typography.bodySmall)
                        val basic = listOf(ExerciseType.SENTENCE_ORDER,ExerciseType.SENTENCE_STEPS,ExerciseType.SENTENCE_WRITING,
                            ExerciseType.SENTENCE_TRANSLATION,ExerciseType.KEYBOARD_PHRASE)
                        val prepared = exerciseReference.last().exercises.filter { it in item.phrase.exerciseTypes }
                        (basic + prepared).forEach { type ->
                            Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                val detail = when (type) {
                                    ExerciseType.SENTENCE_ORDER -> " · уровень ${item.difficultyLevel}"
                                    ExerciseType.KEYBOARD_PHRASE -> " · следующий ввод: ${item.keyboardGapCount} проп."
                                    else -> ""
                                }
                                val available = type != ExerciseType.SENTENCE_TRANSLATION || translationExerciseAvailable(item.phrase.translation)
                                Text(type.title + if (available) detail else " · недоступно", Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall)
                                if (available) Box(if (type == ExerciseType.SENTENCE_ORDER)
                                    Modifier.testTag("mastery.phrase.result.${item.phrase.id}") else Modifier) {
                                    ResultMark(item.exerciseResults[type], Modifier.testTag("mastery.phrase.${item.phrase.id}.${type.name}"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
