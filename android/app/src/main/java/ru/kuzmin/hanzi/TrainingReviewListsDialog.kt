package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.readTrainingReviewList
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr

internal enum class TrainingReviewList { DIFFICULT, DEBTS }
private data class ReviewListRow(val card: HanziCard, val schedule: ScheduledCard)

@Composable
internal fun TrainingReviewListsDialog(kind: TrainingReviewList, db: HanziDatabase, languageCode: String,
    config: SchedulerConfig, now: Long, answer: HeaderAnswer?, onDismiss: () -> Unit) {
    var rows by remember(kind, languageCode, answer) { mutableStateOf<List<ReviewListRow>?>(null) }
    var failed by remember(kind, languageCode, answer) { mutableStateOf(false) }
    LaunchedEffect(kind, languageCode, answer) {
        try {
            rows = withContext(Dispatchers.IO) {
                val difficult = kind == TrainingReviewList.DIFFICULT
                val stored = db.readTrainingReviewList(difficult).associateBy { it.cardId }.toMutableMap()
                // Answers shown on screen are committed on Next; include their read-only projection.
                db.headerAnswerStates(answer, config, now).second.forEach { (id, state) ->
                    if (if (difficult) state.difficultUntil > 0 else state.exerciseDebts.isNotEmpty()) stored[id] = state
                    else stored.remove(id)
                }
                val schedules = stored.values.sortedWith(if (difficult)
                    compareBy<ScheduledCard> { it.difficultUntil }.thenBy { it.cardId }
                else compareBy<ScheduledCard> { it.enqueuedAt }.thenBy { it.cardId })
                val cards = db.getCardsByIds(schedules.map { it.cardId }, languageCode).associateBy { it.id }
                schedules.mapNotNull { state -> cards[state.cardId]?.let { ReviewListRow(it, state) } }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (_: Exception) { failed = true }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("training.reviewList.dialog"),
        title = { Text(if (kind == TrainingReviewList.DIFFICULT)
            tr("Сложные карточки", "Difficult cards") else tr("Долги по упражнениям", "Exercise debts")) },
        text = {
            val content = rows
            when {
                failed -> Text(tr("Не удалось загрузить список. Попробуйте ещё раз.", "Could not load the list. Please try again."))
                content == null -> CircularProgressIndicator()
                content.isEmpty() -> Text(if (kind == TrainingReviewList.DIFFICULT)
                    tr("Отложенных карточек нет.", "There are no postponed cards.")
                    else tr("Карточек с долгами нет.", "There are no cards with exercise debts."))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(content, key = { _, row -> row.card.id }) { index, row ->
                        val state = row.schedule
                        val count = when {
                            state.status == CardStatus.MASTERED -> config.correctAnswersPerCycle
                            state.status == CardStatus.REVIEW_WAITING && state.nextReviewAt > now -> config.correctAnswersPerCycle
                            state.status == CardStatus.REVIEW_WAITING -> config.reviewStartingCorrectAnswers
                            else -> state.cycleCorrect
                        }
                        Column(Modifier.fillMaxWidth().testTag("training.reviewList.card.${row.card.id}"),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${index + 1}. ${row.card.hanzi} · ${row.card.pinyin}", fontSize = 21.sp)
                            Text(row.card.translation, style = MaterialTheme.typography.bodyMedium)
                            Text(tr("Правильных ответов: $count / ${config.correctAnswersPerCycle}",
                                "Correct answers: $count / ${config.correctAnswersPerCycle}"), style = MaterialTheme.typography.bodySmall)
                            if (kind == TrainingReviewList.DIFFICULT) Text(
                                if (state.difficultUntil > now) tr("Осталось: ", "Remaining: ") + cardReviewTimer(state.difficultUntil - now)
                                else tr("Пауза закончилась; ожидает места в стеке.", "Pause ended; waiting for a stack slot."),
                                style = MaterialTheme.typography.bodySmall)
                            Text(tr("Долгов: ${state.exerciseDebts.size}", "Debts: ${state.exerciseDebts.size}"),
                                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            state.exerciseDebts.forEachIndexed { debtIndex, type ->
                                Text("${debtIndex + 1}. ${type.title}", style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider(Modifier.padding(top = 5.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Закрыть", "Close")) } },
    )
}
