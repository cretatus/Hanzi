package ru.kuzmin.hanzi

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import ru.kuzmin.hanzi.LocalizedText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardScheduler
import ru.kuzmin.hanzi.training.componentWordPrompt
import ru.kuzmin.hanzi.training.CardAnswerMode
import ru.kuzmin.hanzi.training.ExerciseForm
import ru.kuzmin.hanzi.training.descriptor
import ru.kuzmin.hanzi.training.isUnambiguousExercise
import ru.kuzmin.hanzi.training.rotationBaseAvailable
import ru.kuzmin.hanzi.training.HanziFontMode
import ru.kuzmin.hanzi.training.handwrittenHanzi
import ru.kuzmin.hanzi.training.isSpokenPinyinPrompt
import ru.kuzmin.hanzi.training.hasSpokenPrompt
import ru.kuzmin.hanzi.ui.HandwrittenHanziFont
import ru.kuzmin.hanzi.ui.HanziFontComparison
import ru.kuzmin.hanzi.ui.handwrittenHanziStyle
import ru.kuzmin.hanzi.ui.styledHanzi
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.learnedMatchingWordIds
import ru.kuzmin.hanzi.training.standaloneMatchingCards
import ru.kuzmin.hanzi.training.standaloneMatchingAvailable
import ru.kuzmin.hanzi.training.matchingCycleCorrectCounts
import ru.kuzmin.hanzi.training.exerciseCommentPrompt
import ru.kuzmin.hanzi.training.exerciseScreenText
import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.training.localWordsCompletedAfterAnswer
import ru.kuzmin.hanzi.training.PhraseVocabulary
import ru.kuzmin.hanzi.training.PhraseUnlockPlanner
import ru.kuzmin.hanzi.training.PhraseWordState
import ru.kuzmin.hanzi.training.WordMatchingBoard
import ru.kuzmin.hanzi.training.PhraseMatchingQueue
import ru.kuzmin.hanzi.training.StatisticsPeriods
import ru.kuzmin.hanzi.training.phraseMatchingContent
import ru.kuzmin.hanzi.training.phraseMatchingFillerIds
import ru.kuzmin.hanzi.training.balancedPhraseMatchingCards
import ru.kuzmin.hanzi.training.unusedPhraseMatchingFillers
import ru.kuzmin.hanzi.training.orderedPhraseMatchingFillers
import ru.kuzmin.hanzi.training.postMatchingDrillIds
import ru.kuzmin.hanzi.training.remainingWordDrillIds
import ru.kuzmin.hanzi.training.phraseMatchingWordKey
import ru.kuzmin.hanzi.training.phraseWordsLearned
import ru.kuzmin.hanzi.training.remainingNewPhraseIds
import ru.kuzmin.hanzi.training.phraseAssemblyWords
import ru.kuzmin.hanzi.training.phraseMatchingRequiredCards
import ru.kuzmin.hanzi.training.answerSharedPhraseWord
import ru.kuzmin.hanzi.training.answerPhraseMatching
import ru.kuzmin.hanzi.training.wordMatchingCandidates
import ru.kuzmin.hanzi.training.matchingSelectionCards
import ru.kuzmin.hanzi.training.isWordMatching
import ru.kuzmin.hanzi.training.SchedulerConfig
import ru.kuzmin.hanzi.training.SwitchableTrainingClock
import ru.kuzmin.hanzi.training.canBuildToneExercise
import ru.kuzmin.hanzi.training.toneOptions
import ru.kuzmin.hanzi.training.completeWordAnswerOptions
import ru.kuzmin.hanzi.training.isAvailableForVoluntaryReview
import ru.kuzmin.hanzi.training.selectWritingCharacter
import ru.kuzmin.hanzi.training.translationWords
import ru.kuzmin.hanzi.training.translationExerciseAvailable
import ru.kuzmin.hanzi.training.makeTranslationTask
import ru.kuzmin.hanzi.training.translationAnswerIsCorrect
import ru.kuzmin.hanzi.training.worstReviewExercise
import ru.kuzmin.hanzi.training.translationRepeatAvailable
import ru.kuzmin.hanzi.training.sentenceOrderCorrectJoins
import ru.kuzmin.hanzi.training.sentenceOrderSeparators
import ru.kuzmin.hanzi.training.makeSentenceOrderTask
import ru.kuzmin.hanzi.training.advanceNewPhraseQueue
import ru.kuzmin.hanzi.training.shouldMatchAfterSentence
import ru.kuzmin.hanzi.ui.theme.HanziTheme
import ru.kuzmin.hanzi.ui.LocalAppLanguage
import ru.kuzmin.hanzi.ui.tr
import ru.kuzmin.hanzi.ui.translateFixedUiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.math.roundToInt
import java.util.Locale

/** Common exercise form; the caller owns scoring, scheduling and retries. */
@Composable
internal fun ColumnScope.ExerciseAnswerBody(
    question: TrainingQuestion,
    selected: String?,
    sentenceSlots: ru.kuzmin.hanzi.training.SentenceSlots,
    onSlotsChanged: (ru.kuzmin.hanzi.training.SentenceSlots) -> Unit,
    onAnswer: (String) -> Unit,
    pronounce: (String) -> Unit,
    soundEnabled: Boolean,
    onWritingCompleted: (Int) -> Unit = {},
    onHint: () -> Unit = {},
    feedbackCard: HanziCard = question.card,
    feedbackPhrase: DictionaryPhrase? = question.phrase,
    wordFont: FontFamily? = null,
    handwrittenWord: Boolean = false,
    wordFontAllowed: Boolean = false,
    isPhraseTraining: Boolean = false,
    speechUnavailable: Boolean = false,
    writingCharacter: WritingCharacter? = null,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
    guided: Boolean = false,
    guidedStartWithVerification: Boolean = false,
    guidedRevealedCharacters: Set<String>? = null,
    componentVocabulary: List<HanziCard> = listOf(question.card),
    componentSampleVisible: Boolean = false,
    keyboardWritingCharacters: Map<String, WritingCharacter> = emptyMap(),
    onKeyboardHint: () -> Unit = {},
    phraseWords: PhraseWordDisplay = PhraseWordDisplay(),
    onPhraseKeyboardCheck: ((Set<String>, String) -> Unit)? = null,
    onCardInfo: ((Long) -> Unit)? = null,
) {
    val type = question.type
    val speakWord: (String) -> Unit = { if (soundEnabled) pronounce(it) }
    val fixedWordChoices = question.usesFixedWordChoices()
    if (fixedWordChoices) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val contentHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(scrollState).testTag("training.content")) {
            FixedWordChoiceBody(question, selected, feedbackCard, wordFont, handwrittenWord,
                soundEnabled,
                onAnswer = onAnswer,
                pronounce = pronounce, modifier = Modifier.fillMaxWidth().height(contentHeight))
        }
    } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState).testTag("training.content"),
        horizontalAlignment = Alignment.CenterHorizontally) {
    Spacer(Modifier.height(16.dp))
    Text(
        if (type == ExerciseType.WRITE_HANZI) {
            if (question.writingCharacterTotal > 1) {
                val maskedWord = question.card.hanzi.mapIndexed { index, character ->
                    if (guidedRevealedCharacters != null) {
                        if (character.toString() in guidedRevealedCharacters) character.toString() else "＿"
                    } else if (index == question.writingCharacterIndex || guided && character.toString() == question.writingHanzi) "＿" else character.toString()
                }.joinToString("")
                tr("Дополните слово: $maskedWord", "Complete the word: $maskedWord")
            } else tr("Напишите иероглиф", "Write the character")
        } else type.prompt,
        style = if (guidedRevealedCharacters != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
    )
    if (type == ExerciseType.WRITE_HANZI) {
        val remaining = question.writingRequiredTailStrokes
        if (remaining > 0) Text(
            tr(
                "Осталось дорисовать: $remaining ${pluralNoun(remaining, "черту", "черты", "черт", "stroke", "strokes")}",
                "Strokes left to draw: $remaining",
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(Modifier.height(16.dp))
    if (type.isAudioExercise() || question.writingPromptSource == WritingPromptSource.AUDIO) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth(),) {
            Text("🔊", fontSize = 38.sp)
            OutlinedButton(onClick = { pronounce(question.card.hanzi) }, enabled = soundEnabled,
                modifier = Modifier.testTag("training.prompt.replay")) {
                Text(tr("🔊 Прослушать ещё раз", "🔊 Listen again"))
            }
        }
    } else if (type == ExerciseType.HANZI_COMPONENTS) {
        val word = cardHanziKey(question.card.hanzi)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(question.card.translation, style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().testTag("training.question"))
            Text(question.card.pinyin, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().testTag("training.component.pinyin"))
            Text(componentWordPrompt(word, question.correctAnswer, componentSampleVisible || selected != null),
                style = TextStyle(fontSize = 38.sp, lineHeight = 46.sp), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("training.component.word"))
        }
    } else if (type == ExerciseType.KEYBOARD_PINYIN) {
        // The initial keyboard task contains two different prompts; do not
        // render both using the large Hanzi font or the default line height.
        val hasHanzi = question.question == question.card.hanzi ||
            question.question.startsWith(question.card.hanzi + "\n")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (hasHanzi) {
                Text(displayHanzi(question.card.hanzi), style = TextStyle(fontSize = 76.sp, lineHeight = 88.sp),
                    textAlign = TextAlign.Center, fontFamily = wordFont,
                    modifier = Modifier.fillMaxWidth().testTag("training.question").semantics { handwrittenHanziStyle = handwrittenWord })
            }
            val translation = if (hasHanzi) question.question.substringAfter('\n', "") else question.question
            if (translation.isNotBlank()) Text(translation, style = TextStyle(fontSize = 24.sp, lineHeight = 32.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag(if (hasHanzi) "training.question.translation" else "training.question"))
        }
    } else {
        if (!type.isAssemblyExercise() && type != ExerciseType.KEYBOARD_PHRASE && question.phrase?.content?.contains(question.correctAnswer) == false) {
            SpokenPhrase(question.phrase.content, phraseWords, speakWord)
        }
        if (question.phrase != null && question.question == question.phrase.content)
            SpokenPhrase(question.question, phraseWords, speakWord, Modifier.testTag("training.question"))
        else Text(
            displayHanzi(if (type == ExerciseType.KEYBOARD_PHRASE) question.question.substringBeforeLast('\n') else question.question),
            fontSize = if (question.phrase != null || guided && type == ExerciseType.WRITE_HANZI) 22.sp else if (type.hanziIsQuestion()) 76.sp else 34.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("training.question").semantics { handwrittenHanziStyle = handwrittenWord },
            fontFamily = wordFont,
        )
        if (type.isSpokenPinyinPrompt() && soundEnabled) {
            OutlinedButton(onClick = { pronounce(question.card.hanzi) }, modifier = Modifier.testTag("training.prompt.replay")) {
                Text(tr("🔊 Прослушать ещё раз", "🔊 Listen again"))
            }
        }
        if (type == ExerciseType.SENTENCE_TRANSLATION) OutlinedButton(
            onClick = { pronounce(question.phrase?.content.orEmpty()) }, enabled = soundEnabled,
        ) { Text(tr("🔊 Прослушать фразу", "🔊 Listen to sentence")) }
    }
    if (selected != null && type != ExerciseType.HANZI_COMPONENTS) {
        Spacer(Modifier.height(14.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (!isPhraseTraining) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (wordFontAllowed) HanziFontComparison(feedbackCard.hanzi, Modifier.weight(1f))
                    else Text(displayHanzi(feedbackCard.hanzi), fontSize = 28.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    val replayDescription = tr("Озвучить слово", "Play word")
                    OutlinedButton(onClick = { pronounce(feedbackCard.hanzi) }, enabled = soundEnabled,
                        modifier = Modifier.size(48.dp).testTag("training.word.replay").semantics { contentDescription = replayDescription },
                        contentPadding = PaddingValues(0.dp)) { Text("🔊") }
                }
                Text(feedbackCard.pinyin, fontWeight = FontWeight.Medium)
                Text(feedbackCard.translation)
                if (feedbackCard.note.isNotBlank()) {
                    Text(feedbackCard.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                }
                feedbackPhrase?.let { phrase ->
                    if (!isPhraseTraining) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Фраза", "Phrase"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { pronounce(phrase.content) }, enabled = soundEnabled) {
                            Text(tr("🔊 Повторить предложение", "🔊 Repeat sentence"))
                        }
                    }
                    if (type == ExerciseType.SENTENCE_ORDER) Text(phrase.content)
                    else SpokenPhrase(phrase.content, phraseWords, speakWord, onCardInfo = onCardInfo)
                    if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, style = MaterialTheme.typography.bodySmall)
                    if (phrase.translation.isNotBlank()) {
                        Text(phrase.translation, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (speechUnavailable) Text(
            "Китайский голос недоступен. Установите голос «китайский (упрощённый)» в настройках синтеза речи телефона.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    if (selected != null && type == ExerciseType.WRITE_HANZI) Spacer(Modifier.height(18.dp))
    if (type == ExerciseType.WRITE_HANZI) {
        writingCharacter?.let { character -> key(question.card.id, type) {
            WritingAnswerField(
                character = character,
                requiredTailStrokes = question.writingRequiredTailStrokes,
                modifier = Modifier.fillMaxWidth(),
                onHint = onHint,
                onCompleted = { credit ->
                    if (soundEnabled && (credit > 0 || credit == -1)) pronounce(character.hanzi)
                    onWritingCompleted(credit)
                },
                startWithHint = guided,
                startWithVerification = guidedStartWithVerification,
                onTracingStarted = { if (soundEnabled) pronounce(character.hanzi) },
            )
        } }
    } else if (type in ru.kuzmin.hanzi.training.keyboardTypes) {
        KeyboardAnswerField(question, selected, keyboardWritingCharacters, onKeyboardHint, pronounce, soundEnabled,
            phraseWords, onPhraseKeyboardCheck, onAnswer)
    } else if (type.isAssemblyExercise() && question.sentenceOrderTask != null) {
        SentenceAssemblyContent(question, sentenceSlots, selected, onSlotsChanged, pronounce = {
            if(soundEnabled) pronounce(it)
        }, componentVocabulary=componentVocabulary, phraseWords = phraseWords, onCardInfo = onCardInfo)
    } else question.options.forEachIndexed { index, answer ->
        val color = when {
            selected == null -> MaterialTheme.colorScheme.surfaceVariant
            answer == question.correctAnswer -> Color(0xFFB9E7C3)
            answer == selected -> Color(0xFFFFC1C1)
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
        ElevatedButton(
            onClick = { if (selected == null) onAnswer(answer) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                .testTag(if (answer == question.correctAnswer) "training.answer.correct" else "training.answer.$index"),
            colors = ButtonDefaults.elevatedButtonColors(containerColor = color),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(displayHanzi(answer), fontSize = if (answer.any { it in '\u3400'..'\u9fff' }) 28.sp else 18.sp, fontFamily = wordFont)
                if (selected != null) question.optionCards[answer]?.let { option ->
                    Text(ru.kuzmin.hanzi.training.wordChoiceDetails(question.type, option),
                        style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp),
                        modifier = Modifier.testTag("training.option.details.$index"))
                }
            }
            if (selected != null && answer == question.correctAnswer) Text("✓", color = Color(0xFF18733B), fontWeight = FontWeight.Bold)
            else if (answer == selected) Text("✕", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
        }
    }
    }
}

internal fun TrainingQuestion.usesFixedWordChoices() =
    phrase == null && (options.isNotEmpty() || type == ExerciseType.HANZI_TO_TONE_GRID) && type != ExerciseType.WRITE_HANZI

@Composable
internal fun ExerciseResultLine(
    question: TrainingQuestion, selected: String?, writingCorrectCredit: Int = 0,
    isAdvancing: Boolean = false, advanceError: String? = null, guided: Boolean = false,
) {
    val type = question.type
    val fixedWordChoices = question.usesFixedWordChoices()
    val isCorrect = selected == question.correctAnswer
    if (fixedWordChoices || type.isSequential || selected != null || isAdvancing || advanceError != null) Box(
        Modifier.fillMaxWidth().then(if (fixedWordChoices || type.isSequential) Modifier.height(32.dp) else Modifier.heightIn(min = 32.dp)).testTag("training.result"),
        contentAlignment = Alignment.Center,
    ) {
        if (advanceError != null) Text(
            advanceError!!,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        ) else if (selected == null && isAdvancing) Text(
            tr("Подготавливаем следующую карточку…", "Preparing the next card…"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        ) else if (selected != null) Text(
            when {
                !guided && type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1 -> tr("По образцу — −1 к серии", "Traced — streak reduced by 1")
                guided && type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -2 -> tr("Пропущено", "Skipped")
                isCorrect -> tr("Верно", "Correct")
                else -> tr("Не верно", "Incorrect")
            },
            color = if (isCorrect) Color(0xFF18733B) else if (!guided && type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Medium,
            modifier = if (guided && isCorrect) Modifier.testTag("training.educational.correct") else Modifier,
        )
    }
}

@Composable
internal fun ExerciseAssemblyFooter(
    question: TrainingQuestion, selected: String?,
    sentenceSlots: ru.kuzmin.hanzi.training.SentenceSlots,
    onSlotsChanged: (ru.kuzmin.hanzi.training.SentenceSlots) -> Unit,
    onAnswer: (String) -> Unit,
) {
    val type = question.type
    val orderedTokens = sentenceSlots.chosen
    if (type.isAssemblyExercise() && question.sentenceOrderTask != null && selected == null) {
        Row(Modifier.fillMaxWidth().testTag("training.footer"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onSlotsChanged(sentenceSlots.undo()) },
                enabled = orderedTokens.isNotEmpty(), modifier = Modifier.weight(1f).testTag("training.order.undo")) {
                Text(tr("Убрать последнее", "Undo last"))
            }
            Button(onClick = {
                val task = checkNotNull(question.sentenceOrderTask)
                if (!sentenceSlots.isComplete(task)) return@Button
                val correct = if (type == ExerciseType.SENTENCE_TRANSLATION) translationAnswerIsCorrect(task, orderedTokens) else task.isCorrect(orderedTokens)
                onAnswer(if (correct) question.correctAnswer else "__sentence_order_failed__")
            }, enabled = sentenceSlots.isComplete(checkNotNull(question.sentenceOrderTask)),
                modifier = Modifier.weight(1f).testTag("training.order.check")) { Text(tr("Проверить", "Check")) }
        }
    }
}
