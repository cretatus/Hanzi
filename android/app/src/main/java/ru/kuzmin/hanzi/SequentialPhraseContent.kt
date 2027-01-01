package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.data.cardHanziKey
import ru.kuzmin.hanzi.training.sentenceOrderSeparators
import ru.kuzmin.hanzi.ui.tr

internal class SequentialPhraseNavigation {
    val index = mutableIntStateOf(0)
    val solved = mutableStateOf(false)
    val failed = mutableStateOf(false)
    val finished = mutableStateOf(false)
    val balanceEvents = mutableStateListOf<ru.kuzmin.hanzi.training.MatchingBalanceEvent>()
    val previouslyLearned = mutableSetOf<Long>()
    val debtWords = mutableSetOf<Long>()

    fun next(lastIndex: Int): Boolean {
        if (!solved.value || finished.value) return false
        if (index.intValue == lastIndex) {
            finished.value = true
            return true
        }
        index.intValue++
        solved.value = false
        failed.value = false
        return false
    }
}

/** Each tap is saved before the learner can continue to the next word. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun SequentialPhraseContent(question: TrainingQuestion, pronounce: (String) -> Unit,
    onAttempt: suspend (HanziCard, HanziCard) -> Boolean,
    modifier: Modifier = Modifier, navigation: SequentialPhraseNavigation = remember(question) { SequentialPhraseNavigation() },
    writingCharacters: Map<String, WritingCharacter> = emptyMap(),
    onWrittenWord: suspend (HanziCard, List<Pair<String, Int>>, Int) -> Boolean = { _, _, _ -> false },
    phraseWords: PhraseWordDisplay = PhraseWordDisplay(),
    onChainComplete: (() -> Unit)? = null,
    wordStates: Map<Long, ScheduledCard> = emptyMap(),
    nowMillis: Long = 0L, onCardInfo: ((Long) -> Unit)? = null) {
    val steps = question.sequentialSteps
    val index by navigation.index
    var solved by navigation.solved
    var failed by navigation.failed
    var saving by remember(question) { mutableStateOf(false) }
    var saveFailed by remember(question) { mutableStateOf(false) }
    var readingPart by remember(question, index) { mutableStateOf<Pair<Int, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    val step = steps.getOrNull(index) ?: return
    val rejected = remember(question,index) { mutableStateListOf<Long>() }
    val complete = navigation.finished.value
    val drawing = question.type == ru.kuzmin.hanzi.data.ExerciseType.SENTENCE_WRITING
    val listening = question.sequentialAudioPrompt
    LaunchedEffect(question,index) { if (listening && !complete) pronounce(step.target.hanzi) }
    val separators = remember(question) { sentenceOrderSeparators(question.phrase?.content ?: question.correctAnswer,
        steps.map { cardHanziKey(it.target.hanzi) }) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val minimumChoices = (48 * step.options.size + 6 * (step.options.size - 1).coerceAtLeast(0)).dp
        val upperHeight = if (complete) maxHeight else if (drawing) 120.dp.coerceAtMost(maxHeight / 3) else
            (maxHeight - minimumChoices - 6.dp).coerceAtLeast(0.dp).coerceAtMost(224.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().height(upperHeight),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!complete) {
                    if (listening) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(step.target.pinyin, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).testTag("sentence.steps.prompt"))
                        OutlinedButton(onClick = { pronounce(step.target.hanzi) }) { Text(tr("Прослушать", "Listen")) }
                    } else Text(if (drawing) "${step.target.translation} — ${step.target.pinyin}" else tr("Следующее слово: ${step.target.translation}", "Next word: ${step.target.translation}"),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("sentence.steps.prompt"))
                }
                val phraseScroll = rememberScrollState()
                LaunchedEffect(index, solved, complete) {
                    if (complete) phraseScroll.scrollTo(0)
                    else snapshotFlow { phraseScroll.maxValue }.collect { max ->
                        if (max != Int.MAX_VALUE) phraseScroll.scrollTo(max)
                    }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(phraseScroll)
                    .testTag("sentence.steps.scroll"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            steps.take(index + if (solved) 1 else 0).forEachIndexed { i, part ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (separators[i].isNotEmpty()) Text(separators[i], fontSize = 22.sp)
                                    val word = cardHanziKey(part.target.hanzi)
                                    val fallback = phraseWords.info[word]
                                    val info = wordStates[part.target.id]?.let { state ->
                                        PhraseWordInfo(part.target.pinyin,
                                            chainBuiltWordStatus(state, nowMillis, fallback?.status ?: PhraseWordStatus.LEARNING),
                                            part.target.id)
                                    } ?: fallback ?: PhraseWordInfo(part.target.pinyin, PhraseWordStatus.NEW)
                                    PhraseWordChip(word, info, pronounce,
                                        Modifier.testTag("sentence.steps.built.$i"),
                                        onInfo = onCardInfo?.let { cb -> ({ cb(part.target.id) }) })
                                }
                            }
                            if (complete && separators.last().isNotEmpty()) Text(separators.last(), fontSize = 22.sp)
                        }
                    }
                    if (complete) {
                        Card(Modifier.fillMaxWidth().testTag("sentence.steps.feedback"),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                question.phrase?.let { phrase ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(tr("Фраза", "Phrase"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                        OutlinedButton(onClick = { pronounce(phrase.content) }) { Text(tr("Повторить фразу", "Repeat sentence")) }
                                    }
                                    if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(question.phrase?.translation?.takeIf { it.isNotBlank() } ?: question.question,
                                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("sentence.steps.translation"))
                            }
                        }
                    }
                }
                if (failed && !solved) Text(tr("Неверно. Попробуйте ещё раз.", "Incorrect. Try again."),
                    color = MaterialTheme.colorScheme.error)
                if (saveFailed) Text(tr("Не удалось сохранить ответ. Попробуйте ещё раз.", "Could not save your answer. Try again."),
                    color = MaterialTheme.colorScheme.error)
            }
            if (!complete && drawing) {
                key(index) {
                    val word = cardHanziKey(step.target.hanzi).map { it.toString() }
                    var characterIndex by remember { mutableIntStateOf(0) }
                    var hints by remember { mutableIntStateOf(0) }
                    val successful = remember { mutableStateListOf<Pair<String, Int>>() }
                    fun saveWord() {
                        if (saving) return
                        saving = true
                        saveFailed = false
                        scope.launch {
                            try {
                                if (onWrittenWord(step.target, successful.toList(), hints)) {
                                    pronounce(step.target.hanzi)
                                    solved = true
                                    if (navigation.next(steps.lastIndex)) onChainComplete?.invoke()
                                } else saveFailed = true
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { saveFailed = true }
                            finally { saving = false }
                        }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(word.mapIndexed { i, glyph -> if (i < characterIndex) glyph else "□" }.joinToString(" "),
                            fontSize = 30.sp, modifier = Modifier.testTag("sentence.writing.mask"))
                        val character = word.getOrNull(characterIndex)?.let(writingCharacters::get)
                        if (character != null) key(characterIndex) {
                            WritingAnswerField(character, character.strokes.size,
                                modifier = Modifier.fillMaxWidth(), phraseWriting = true,
                                onCompleted = { credit ->
                                    if (credit > 0) successful.add(character.hanzi to character.strokes.size) else hints++
                                    characterIndex++
                                    if (characterIndex == word.size) saveWord()
                                })
                        }
                        if (saving) CircularProgressIndicator()
                        if (saveFailed && characterIndex == word.size) Button(onClick = ::saveWord) {
                            Text(tr("Повторить сохранение", "Retry saving"))
                        }
                    }
                }
            } else if (!complete) {
                Spacer(Modifier.height(6.dp))
                Column(Modifier.fillMaxWidth().weight(1f).testTag("training.choice.options"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    step.options.forEachIndexed { optionIndex, option ->
                        val correct = option.id == step.target.id
                        val background = when {
                            solved && correct -> Color(0xFFB9E7C3)
                            option.id in rejected -> Color(0xFFFFC1C1)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        fun choose(primary: Boolean) {
                            if (option.id in rejected) return
                            readingPart = optionIndex to primary
                            if (saving || solved) return
                            saving = true
                            saveFailed = false
                            pronounce(option.hanzi)
                            scope.launch {
                                try {
                                    if (onAttempt(step.target, option)) {
                                        if (correct) {
                                            solved = true
                                            if (index == steps.lastIndex && onChainComplete != null && navigation.next(steps.lastIndex)) {
                                                onChainComplete()
                                            }
                                        } else {
                                            rejected.add(option.id)
                                            failed = true
                                        }
                                    } else saveFailed = true
                                } catch (cancelled: CancellationException) { throw cancelled
                                } catch (_: Exception) { saveFailed = true
                                } finally { saving = false }
                            }
                        }
                        ElevatedButton(onClick = { choose(true) },
                            enabled = option.id !in rejected,
                            modifier = Modifier.fillMaxWidth().weight(1f).testTag("sentence.steps.option.${option.id}"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.elevatedButtonColors(containerColor = background)) {
                            ChoiceScrollableText(option.hanzi, readingPart == (optionIndex to true),
                                TextStyle(fontSize = 36.sp, lineHeight = 43.2.sp, fontWeight = FontWeight.Medium),
                                null, Modifier.weight(1f).fillMaxHeight(), onClick = { choose(true) }, minimumFontSize = 18f)
                            if (solved || option.id in rejected) {
                                Spacer(Modifier.width(10.dp))
                                ChoiceScrollableText("${option.pinyin} · ${option.translation}", readingPart == (optionIndex to false),
                                    TextStyle(fontSize = 15.sp, lineHeight = 19.sp), null,
                                    Modifier.weight(1f).fillMaxHeight(), onClick = { choose(false) }, minimumFontSize = 13f)
                            }
                        }
                    }
                }
            }
        }
    }
}
