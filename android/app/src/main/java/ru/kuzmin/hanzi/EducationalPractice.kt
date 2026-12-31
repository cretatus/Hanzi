package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

internal fun componentAssemblyQuestion(card: HanziCard, parts: Map<String,HanziParts>, stack: List<HanziCard> = emptyList(),
    target: String? = null): TrainingQuestion? {
    val entry = card.hanzi.mapNotNull { parts[it.toString()] }
        .filter { it.reliable && it.leaves.size >= 2 && (target == null || it.hanzi == target) }.randomOrNull() ?: return null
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
    hanziFontMode: HanziFontMode = HanziFontMode.MIXED, startWithVerification: Boolean = false) {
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
        PracticeHeader(tr("Обучающее упражнение", "Guided practice"), onBack)
        if (exercise == null) {
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(tr("Пропустить", "Skip")) }
        } else key(exercise, revision) {
            val attempt = remember(exercise, revision) {
                if (exercise.type == ExerciseType.HANZI_COMPONENTS && exercise.sentenceOrderTask != null) {
                    val original = exercise.sentenceOrderTask
                    val task = componentPracticeTask(original, componentErrors)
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
    } else {
        LaunchedEffect(entry.hanzi, entry.pinyin) {
            if (soundEnabled) pronounce(card.hanzi)
        }
        key(entry, revision) {
            ReinforceCharacter(card, writing, characters, entry.completed,
                soundEnabled, pronounce, onBack) { advance(characters.size) }
        }
    }
}

private enum class ReinforcementStep { VERIFY, TRACE, COMPLETE }

@Composable
private fun ReinforceCharacter(card: HanziCard, writing: WritingCharacter, characters: List<String>, completed: Int,
    soundEnabled: Boolean, pronounce: (String) -> Unit,
    onBack: () -> Unit, onDone: () -> Unit) {
    var step by remember { mutableStateOf(ReinforcementStep.VERIFY) }
    val last = completed == characters.lastIndex
    val mask = card.hanzi.map { glyph ->
        val text = glyph.toString()
        val remaining = characters.drop(completed + if (step == ReinforcementStep.COMPLETE) 1 else 0)
        if (text in remaining) "＿" else text
    }.joinToString("")
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PracticeHeader(tr("Закрепление выученного", "Reinforcing learned word"), onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (card.hanzi.length > 1) tr("Дополните слово: $mask", "Complete the word: $mask")
                else tr("Напишите иероглиф", "Write the character"), style = MaterialTheme.typography.headlineSmall)
            if (step == ReinforcementStep.COMPLETE) {
                if (last) {
                    Text(card.hanzi, style = MaterialTheme.typography.headlineMedium)
                    Text(card.pinyin)
                    Text(card.translation)
                }
                Text(tr("Верно", "Correct"), color = MaterialTheme.colorScheme.primary)
            } else {
                Text(tr("Перевод: ${card.translation}", "Translation: ${card.translation}"),
                    style = MaterialTheme.typography.titleLarge)
                Text(card.pinyin, style = MaterialTheme.typography.titleLarge)
                if (step == ReinforcementStep.TRACE) Text(tr("Обведите иероглиф", "Trace the character"))
                key(step) {
                    WritingAnswerField(writing, writing.strokes.size,
                        allowSkip = false,
                        startWithHint = false,
                        tracingOnly = step == ReinforcementStep.TRACE,
                        onTracingStarted = { if (soundEnabled) pronounce(writing.hanzi) },
                        onCompleted = { result ->
                            if (result != -2) when (step) {
                                ReinforcementStep.TRACE -> step = ReinforcementStep.VERIFY
                                ReinforcementStep.VERIFY -> if (result != 0) {
                                    if (soundEnabled) pronounce(writing.hanzi)
                                    step = ReinforcementStep.COMPLETE
                                } else {
                                    step = ReinforcementStep.TRACE
                                }
                                else -> Unit
                            }
                        })
                }
        }
        }
        if (step == ReinforcementStep.COMPLETE) {
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().testTag("training.educational.next")) {
                Text(tr("Далее", "Next"))
            }
        } else {
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(tr("Пропустить", "Skip")) }
        }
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
