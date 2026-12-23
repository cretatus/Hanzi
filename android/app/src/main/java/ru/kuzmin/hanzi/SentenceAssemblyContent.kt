package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr

/** Ordinary training and repair share the same typography, slots and available words. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentenceAssemblyContent(question: TrainingQuestion,slots: SentenceSlots,selected: String?,
    onChange: (SentenceSlots)->Unit,pronounce: (String)->Unit) {
    val task=question.sentenceOrderTask ?: return
    val extras=(question.orderingTokens.size-task.answerSize).coerceAtLeast(0)
    if(extras>0) Text(if (question.type == ExerciseType.WORD_ASSEMBLY)
        tr("Лишних иероглифов: $extras", "Extra characters: $extras") else tr("Лишних слов: $extras","Extra words: $extras"),
        style=MaterialTheme.typography.bodySmall)
    if(!task.isFullAssembly) Text(tr("Заполните пропуски, нажимая на слова","Fill the gaps by tapping words"),color=MaterialTheme.colorScheme.onSurfaceVariant)
    if(selected==null || (!task.isFullAssembly && question.type != ExerciseType.SENTENCE_TRANSLATION))
        SentenceSlotEditor(task,slots,onChange,pronounce,question.type != ExerciseType.SENTENCE_TRANSLATION,editable=selected==null)
    if(selected!=null) BasicText(
        if(question.type==ExerciseType.SENTENCE_TRANSLATION) AnnotatedString(slots.chosen.joinToString(" ") { it.substringAfter('|') })
        else sentenceOrderAnswerText(task.completedTokens(slots.chosen),task.correctTokens,question.correctAnswer,task.sourceText),
        modifier=Modifier.fillMaxWidth().padding(vertical=8.dp).testTag("training.order.template"),
        style=MaterialTheme.typography.titleLarge.copy(fontSize=22.sp,textAlign=TextAlign.Center))
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
        question.orderingTokens.filterNot { it in slots.chosen }.forEach { token ->
            OutlinedButton(onClick={ onChange(slots.insert(token,task)); if(question.type!=ExerciseType.SENTENCE_TRANSLATION) pronounce(token.substringAfter('|')) },
                enabled=selected==null,modifier=Modifier.testTag("training.order.token.${token.substringBefore('|')}")) {
                Text(token.substringAfter('|'),fontSize=20.sp)
            }
        }
    }
}
