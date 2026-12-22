package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr

private data class QueueCard(val card: HanziCard, val dictionaries: List<String>, val correct: Int)

@Composable
internal fun TrainingQueueDialog(
    context: TrainingQueueContext, currentId: Long, repeatCurrent: Boolean,
    currentCorrect: Int?, db: HanziDatabase, languageCode: String,
    config: SchedulerConfig, now: Long, onDismiss: () -> Unit,
) {
    val clipboard=LocalClipboardManager.current
    val preview = remember(context, currentId, repeatCurrent) { trainingQueuePreview(context, currentId, repeatCurrent) }
    var rows by remember(context, languageCode) { mutableStateOf<Map<Long, QueueCard>?>(null) }
    var failed by remember(context, languageCode) { mutableStateOf(false) }
    LaunchedEffect(context, languageCode) {
        try {
            rows = withContext(Dispatchers.IO) {
                val ids = context.stackIds.distinct()
                val counts = matchingCycleCorrectCounts(db.getScheduledCardsByIds(ids), config.correctAnswersPerCycle,
                    now, config.reviewStartingCorrectAnswers)
                db.getCardsByIds(ids, languageCode).associate { card ->
                    val correct = if (card.id == currentId) currentCorrect ?: counts[card.id] ?: 0 else counts[card.id] ?: 0
                    card.id to QueueCard(card, db.getCardSetNames(card.id), correct)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (_: Exception) { failed = true }
    }
    val currentTitle=tr("Текущая карточка", "Current card")
    val upcomingTitle=tr("Далее в текущем круге", "Next in this round")
    val otherTitle=tr("Остальные карточки стека", "Other cards in the stack")
    val correctLabel=tr("Правильных подряд: ", "Correct streak: ")
    val dictionariesLabel=tr("Словари: ", "Dictionaries: ")
    val emptyLabel=tr("Стек пуст.", "The stack is empty.")
    val endingLabel=tr("Текущий круг завершается.", "This round is ending.")
    val nextRoundLabel=tr("Следующий круг: порядок ещё не определён.", "Next round: order has not been determined yet.")
    val answerNote=tr("После ответа очередь может измениться.", "Your answer may change the queue.")
    val title=tr("Текущий стек", "Current stack")
    val scopeName=context.dictionaryName ?: tr("Общее обучение", "General training")
    val copyText=rows?.let { content -> buildString {
        appendLine(title);appendLine(scopeName);appendLine()
        fun appendCard(id: Long,number: Int?=null) {
            val row=content[id] ?: return
            appendLine((number?.let { "$it. " } ?: "")+row.card.hanzi)
            appendLine(row.card.translation)
            appendLine(correctLabel+row.correct)
            appendLine(dictionariesLabel+row.dictionaries.joinToString(", ").ifBlank { "—" })
            appendLine()
        }
        if(context.stackIds.isEmpty()) appendLine(emptyLabel) else {
            preview.currentId?.let { id -> if(id in content) { appendLine(currentTitle);appendCard(id) } }
            appendLine(upcomingTitle);appendLine(answerNote)
            if(preview.upcomingIds.isEmpty()) appendLine(endingLabel)
            preview.upcomingIds.forEachIndexed { index,id -> appendCard(id,index+1) }
            if(preview.otherIds.isNotEmpty()) {
                appendLine(otherTitle);appendLine(nextRoundLabel)
                preview.otherIds.forEach { appendCard(it) }
            }
        }
    }.trimEnd() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("training.queue.dialog"),
        title = { Column {
            Text(tr("Текущий стек", "Current stack"))
            Text(context.dictionaryName ?: tr("Общее обучение", "General training"),
                style = MaterialTheme.typography.bodyMedium)
        } },
        text = {
            val content = rows
            when {
                failed -> Text(tr("Не удалось загрузить стек. Закройте окно и попробуйте ещё раз.",
                    "Could not load the stack. Close this window and try again."))
                content == null -> CircularProgressIndicator()
                context.stackIds.isEmpty() -> Text(tr("Стек пуст.", "The stack is empty."))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    preview.currentId?.let { id -> content[id]?.let { row -> item(key = "current") {
                        Text(tr("Текущая карточка", "Current card"), fontWeight = FontWeight.Bold)
                        QueueCardRow(row, null)
                    } } }
                    item(key = "upcomingTitle") {
                        Text(tr("Далее в текущем круге", "Next in this round"), fontWeight = FontWeight.Bold)
                        Text(tr("После ответа очередь может измениться.", "Your answer may change the queue."),
                            style = MaterialTheme.typography.bodySmall)
                        if (preview.upcomingIds.isEmpty()) Text(tr("Текущий круг завершается.", "This round is ending."))
                    }
                    itemsIndexed(preview.upcomingIds, key = { _, id -> "next.$id" }) { index, id ->
                        content[id]?.let { QueueCardRow(it, index + 1) }
                    }
                    if (preview.otherIds.isNotEmpty()) {
                        item(key = "otherTitle") {
                            Text(tr("Остальные карточки стека", "Other cards in the stack"), fontWeight = FontWeight.Bold)
                            Text(tr("Следующий круг: порядок ещё не определён.", "Next round: order has not been determined yet."),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        itemsIndexed(preview.otherIds, key = { _, id -> "other.$id" }) { _, id ->
                            content[id]?.let { QueueCardRow(it, null) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Закрыть", "Close")) } },
        dismissButton = {
            TextButton(onClick={ copyText?.let { clipboard.setText(AnnotatedString(it)) } },
                enabled=copyText!=null && !failed,modifier=Modifier.testTag("training.queue.copy")) {
                Text(tr("Скопировать", "Copy"))
            }
        },
    )
}

@Composable
private fun QueueCardRow(row: QueueCard, number: Int?) {
    Column(Modifier.fillMaxWidth().testTag("training.queue.card.${row.card.id}"),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text((number?.let { "$it. " } ?: "") + row.card.hanzi, fontSize = 23.sp)
        Text(row.card.translation, style = MaterialTheme.typography.bodyMedium)
        Text(tr("Правильных подряд: ${row.correct}", "Correct streak: ${row.correct}"),
            style = MaterialTheme.typography.bodySmall)
        Text(tr("Словари: ", "Dictionaries: ") + row.dictionaries.joinToString(", ").ifBlank { "—" },
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(top = 5.dp))
    }
}
