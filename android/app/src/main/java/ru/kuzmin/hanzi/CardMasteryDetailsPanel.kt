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
    var expanded by remember(request.cardId) { mutableStateOf(false) }
    val mastery = request.mastery
    Spacer(Modifier.height(8.dp))
    Text("Упражнения", style = MaterialTheme.typography.titleSmall)
    val types = ExerciseType.entries.filter { it in mastery.exerciseResults }.toMutableList()
    if (mastery.strokeTotal > 0 && ExerciseType.WRITE_HANZI !in types) types.add(ExerciseType.WRITE_HANZI)
    types.forEach { type ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("mastery.exercise.${type.name}"),
            verticalAlignment = Alignment.CenterVertically) {
            Text(type.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            ResultMark(mastery.exerciseResults[type], Modifier.testTag("mastery.result.${type.name}"))
            if (type == ExerciseType.WRITE_HANZI && mastery.strokeTotal > 0) {
                Spacer(Modifier.width(8.dp))
                Text("${mastery.strokePoints}/${mastery.strokeTotal}", color = Color.Black,
                    modifier = Modifier.testTag("mastery.strokes"))
                if (mastery.strokePoints == mastery.strokeTotal) ResultMark(true, Modifier.padding(start = 4.dp))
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
                    }
                    ResultMark(item.lastCorrect, Modifier.testTag("mastery.phrase.result.${item.phrase.id}"))
                }
            }
        }
    }
}
