package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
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
    onChange: (SentenceSlots)->Unit,pronounce: (String)->Unit,
    componentVocabulary: List<HanziCard> = listOf(question.card),
    phraseWords: PhraseWordDisplay = PhraseWordDisplay(),
    onCardInfo: ((Long) -> Unit)? = null) {
    val task=question.sentenceOrderTask ?: return
    val context = LocalContext.current
    val components = remember(question.type, context) {
        if (question.type == ExerciseType.HANZI_COMPONENTS) ComponentData.load(context) else emptyMap()
    }
    val componentHints = remember(question) { mutableStateListOf<String>() }
    fun rememberComponent(glyph: String) {
        if (glyph !in componentHints) componentHints.add(glyph)
    }
    val extras=(question.orderingTokens.size-task.answerSize).coerceAtLeast(0)
    if(extras>0 && question.type != ExerciseType.HANZI_COMPONENTS) Text(when (question.type) {
        ExerciseType.WORD_ASSEMBLY -> tr("Лишних иероглифов: $extras", "Extra characters: $extras")
        ExerciseType.HANZI_COMPONENTS -> tr("Лишних компонентов: $extras", "Extra components: $extras")
        else -> tr("Лишних слов: $extras","Extra words: $extras") },
        style=MaterialTheme.typography.bodySmall)
    if(!task.isFullAssembly && selected == null) Text(if (question.type == ExerciseType.HANZI_COMPONENTS)
        tr("Заполните пропуски компонентами", "Fill the gaps with components")
        else tr("Заполните пропуски, нажимая на слова","Fill the gaps by tapping words"),color=MaterialTheme.colorScheme.onSurfaceVariant)
    val chinesePhrase = question.type == ExerciseType.SENTENCE_ORDER && question.phrase != null
    if(chinesePhrase || selected==null || (!task.isFullAssembly && question.type != ExerciseType.SENTENCE_TRANSLATION))
        SentenceSlotEditor(task,slots,{ changed ->
            if (question.type == ExerciseType.HANZI_COMPONENTS) slots.placed.entries.firstOrNull {
                changed.placed[it.key] != it.value
            }?.let { rememberComponent(it.value.substringAfter('|')) }
            onChange(changed)
        },pronounce,question.type != ExerciseType.SENTENCE_TRANSLATION,editable=selected==null,
            phraseWords = phraseWords.takeIf { chinesePhrase },
            onCardInfo = if (selected == null) null else onCardInfo)
    if(selected!=null && !chinesePhrase) BasicText(
        if(question.type==ExerciseType.SENTENCE_TRANSLATION) AnnotatedString(slots.chosen.joinToString(" ") { it.substringAfter('|') })
        else sentenceOrderAnswerText(task.completedTokens(slots.chosen),task.correctTokens,question.correctAnswer,task.sourceText),
        modifier=Modifier.fillMaxWidth().padding(vertical=8.dp).testTag("training.order.template"),
        style=MaterialTheme.typography.titleLarge.copy(fontSize=22.sp,textAlign=TextAlign.Center))
    val showCorrectComponents = question.type == ExerciseType.HANZI_COMPONENTS &&
        selected != null && selected != question.correctAnswer
    if(showCorrectComponents) {
        val keys = task.words.joinToString(" ")
        Text(tr("Правильные ключи: $keys","Correct components: $keys"),
            style=MaterialTheme.typography.titleMedium.copy(fontSize=22.sp,textAlign=TextAlign.Center),
            modifier=Modifier.fillMaxWidth().padding(vertical=4.dp).testTag("training.component.correctKeys"))
    }
    val describedComponents = if (showCorrectComponents) task.words.distinct() else componentHints
    describedComponents.forEach { glyph -> ComponentHint(glyph, components[glyph],
        componentVocabulary.filter { cardHanziKey(it.hanzi) == glyph }) }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
        slots.availableTokens(question.orderingTokens).forEach { token ->
            val word = token.substringAfter('|')
            val modifier = Modifier.testTag("training.order.token.${token.substringBefore('|')}")
            if (chinesePhrase) {
                if (selected == null) PhraseWordChip(word, phraseWords.info[word], pronounce, modifier,
                    onPlace = { onChange(slots.insert(token,task)) })
            } else {
            OutlinedButton(onClick={
                if (question.type == ExerciseType.HANZI_COMPONENTS) rememberComponent(token.substringAfter('|'))
                onChange(slots.insert(token,task))
                if(question.type!=ExerciseType.SENTENCE_TRANSLATION) pronounce(token.substringAfter('|'))
            },
                enabled=selected==null,modifier=modifier) {
                Text(word,fontSize=20.sp)
            }
            }
        }
    }
}
