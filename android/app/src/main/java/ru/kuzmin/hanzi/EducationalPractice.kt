package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr
import ru.kuzmin.hanzi.ui.HandwrittenHanziFont
import kotlin.random.Random

internal fun componentAssemblyQuestion(card: HanziCard, parts: Map<String,HanziParts>, stack: List<HanziCard> = emptyList()): TrainingQuestion? {
    val entry = card.hanzi.mapNotNull { parts[it.toString()] }.filter { it.reliable && it.leaves.size >= 2 }.randomOrNull() ?: return null
    val preferred = stack.flatMap { word -> word.hanzi.flatMap { parts[it.toString()]?.takeIf { p -> p.reliable }?.leaves.orEmpty() } }
    val catalog = parts.values.filter { it.reliable }.flatMap { it.leaves }
    val extras = (preferred.distinct().shuffled() + catalog.distinct().shuffled())
        .distinct().filterNot { it in entry.leaves }.take(10)
    val task = SentenceOrderTask(entry.leaves,entry.leaves.indices.toSet(),
        (entry.leaves.mapIndexed { i,s -> "$i|$s" } + extras.mapIndexed { i,s -> "x$i|$s" }).shuffled(),entry.decomposition)
    val position = if (card.hanzi.length > 1) "\nИероглиф ${card.hanzi.indexOf(entry.hanzi)+1} из ${card.hanzi.length}" else ""
    return TrainingQuestion(card,ExerciseType.HANZI_COMPONENTS,"${card.translation}\n${card.pinyin}$position",entry.hanzi,emptyList(),
        orderingTokens=task.tokens,orderingAnswerSize=task.answerSize,sentenceOrderTask=task)
}

@Composable
internal fun EducationalPractice(card: HanziCard, question: TrainingQuestion?, writing: WritingCharacter?,
    soundEnabled: Boolean, pronounce: (String)->Unit, onDone: ()->Unit, onBack: ()->Unit,
    hanziFontMode: HanziFontMode = HanziFontMode.MIXED, startWithVerification: Boolean = false,
    learnedWritingCompleted: Set<String>? = null) {
    // The question and all input controls are the same as in ordinary training.
    // Only the result policy differs: practice never grants or removes points.
    val writingPrompt = tr("Перевод: ${card.translation}", "Translation: ${card.translation}") + "\n" + card.pinyin
    val wordPrompt = tr("Перевод: ${question?.question.orEmpty()}", "Translation: ${question?.question.orEmpty()}")
    val exercise = remember(card, question, writing, writingPrompt, wordPrompt) {
        if (writing != null) TrainingQuestion(
            card, ExerciseType.WRITE_HANZI,
            writingPrompt,
            card.hanzi, emptyList(), WritingPromptSource.TRANSLATION,
            writingHanzi = writing.hanzi,
            writingCharacterIndex = card.hanzi.indexOf(writing.hanzi),
            writingCharacterTotal = cardHanziKey(card.hanzi).length,
            writingRequiredTailStrokes = writing.strokes.size,
        ) else if (question?.type == ExerciseType.WORD_ASSEMBLY) question.copy(
            question = wordPrompt)
        else question
    }
    var revision by remember(card.id, exercise) { mutableIntStateOf(0) }
    var componentErrors by remember(card.id, exercise) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        PracticeHeader(if (learnedWritingCompleted != null) tr("Закрепление выученного", "Reinforcing learned word")
            else tr("Обучающее упражнение", "Guided practice"), onBack)
        if (exercise == null) {
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(tr("Пропустить", "Skip")) }
        } else key(exercise, revision) {
            val attempt = remember(exercise, revision) {
                if (exercise.type == ExerciseType.HANZI_COMPONENTS && exercise.sentenceOrderTask != null) {
                    val task = componentPracticeTask(exercise.sentenceOrderTask, componentErrors)
                    exercise.copy(sentenceOrderTask = task, orderingTokens = task.tokens, orderingAnswerSize = task.answerSize)
                } else exercise
            }
            var selected by remember { mutableStateOf<String?>(null) }
            var slots by remember { mutableStateOf(SentenceSlots()) }
            var writingCredit by remember { mutableIntStateOf(0) }
            val correct = selected == exercise.correctAnswer
            val wordFontAllowed = exercise.type !in setOf(ExerciseType.WRITE_HANZI, ExerciseType.SENTENCE_ORDER)
            val handwritten = remember(hanziFontMode) {
                wordFontAllowed && handwrittenHanzi(hanziFontMode,
                    hanziFontMode != HanziFontMode.MIXED || card.correctAnswers > 0, Random.nextBoolean())
            }
            val wordFont = if (!wordFontAllowed) null else if (handwritten) HandwrittenHanziFont else FontFamily.Default
            if (exercise.type !in setOf(ExerciseType.WRITE_HANZI, ExerciseType.WORD_ASSEMBLY, ExerciseType.HANZI_COMPONENTS)) {
                Text(tr("Перевод: ${card.translation}", "Translation: ${card.translation}"),
                    style = MaterialTheme.typography.titleLarge)
            }
            val answer: (String) -> Unit = { value ->
                if (selected == null) {
                    selected = value
                    if (exercise.type == ExerciseType.HANZI_COMPONENTS && value != exercise.correctAnswer) componentErrors++
                    if (soundEnabled && exercise.type == ExerciseType.HANZI_TO_TONE_GRID && value == exercise.correctAnswer) pronounce(card.hanzi)
                }
            }
            ExerciseAnswerBody(
                attempt, selected, slots, { slots = it },
                onAnswer = answer, pronounce = pronounce, soundEnabled = soundEnabled,
                wordFont = wordFont, handwrittenWord = handwritten, wordFontAllowed = wordFontAllowed,
                writingCharacter = writing, guided = true,
                guidedStartWithVerification = startWithVerification,
                guidedRevealedCharacters = learnedWritingCompleted,
                componentSampleVisible = componentErrors > 0,
                onWritingCompleted = { credit ->
                    writingCredit = credit
                    if (credit == -2) onDone()
                    else answer(if (credit != 0) exercise.correctAnswer else "__writing_failed__")
                },
            )
            ExerciseResultLine(exercise, selected, writingCredit, guided = true)
            ExerciseAssemblyFooter(attempt, selected, slots, { slots = it }, answer)
            if (selected != null) {
                if (correct) Button(onClick = onDone,
                    modifier = Modifier.fillMaxWidth().testTag("training.educational.next")) { Text(tr("Далее", "Next")) }
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDone, modifier = Modifier.weight(1f)) { Text(tr("Пропустить", "Skip")) }
                    Button(onClick = { revision++ }, modifier = Modifier.weight(1f)) { Text(tr("Повторить", "Retry")) }
                }
            } else if (writing == null) OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Пропустить", "Skip"))
            }
        }
    }
}

@Composable
internal fun LearnedWordWritingPractice(db: HanziDatabase, entry: FirstLearningWriting,
    writingCharacters: Map<String, WritingCharacter>, revision: Int, soundEnabled: Boolean,
    pronounce: (String) -> Unit, onBack: () -> Unit, hanziFontMode: HanziFontMode, onAdvance: () -> Unit) {
    val card = remember(entry) {
        db.findCardsByHanzi(entry.hanzi).firstOrNull { cardReadingKey(it.pinyin) == cardReadingKey(entry.pinyin) }
    }
    val characters = firstLearningWritingCharacters(entry.hanzi, writingCharacters.keys)
    val writing = characters.getOrNull(entry.completed)?.let(writingCharacters::get)
    fun advance(total: Int) {
        db.advanceFirstLearningWriting(entry, total)
        onAdvance()
    }
    if (card == null || writing == null) {
        LaunchedEffect(entry, revision) { advance(0) }
    } else key(entry, revision) {
        EducationalPractice(card, null, writing, soundEnabled, pronounce, { advance(characters.size) }, onBack, hanziFontMode,
            startWithVerification = true, learnedWritingCompleted = characters.take(entry.completed).toSet())
    }
}

@Composable
private fun PracticeHeader(title: String,onBack: ()->Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ExerciseBackButton(onBack,Modifier.width(64.dp).testTag("training.back"),compact=true)
        Text(title,style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
    }
}
