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

@Composable
internal fun Home(
    sets: List<CardSet>,
    stats: DashboardStats,
    settings: TrainingSettings?,
    onOpen: (CardSet) -> Unit,
    onCreate: () -> Unit,
    onMode: () -> Unit,
    onContinue: () -> Unit,
    onDetailedStats: () -> Unit,
    onLearnSet: (CardSet) -> Unit,
    onLearnPhrases: (CardSet, Boolean) -> Unit,
    language: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    dictionaryListState: LazyListState,
    onReview: () -> Unit,
    onReviewSet: (CardSet) -> Unit,
    onPrograms: (CardSet) -> Unit = {},
    studyOrder: List<StudyDictionary>,
    onStudyOrderChange: (List<StudyDictionary>) -> Unit,
) {
    val visibleSets = remember(sets, studyOrder) {
        orderedHomeDictionaries(sets, studyOrder)
    }
    val restoredAnchor = remember(dictionaryListState) {
        dictionaryListState.firstVisibleItemIndex to dictionaryListState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(dictionaryListState) {
        // The first edge-to-edge measurement can precede window insets and
        // clamp a restored position at the list end. Restore after layout settles.
        withFrameNanos { }
        withFrameNanos { }
        dictionaryListState.scrollToItem(restoredAnchor.first, restoredAnchor.second)
    }
    var learningChoiceSet by remember { mutableStateOf<CardSet?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val modeDescription = tr("Режим обучения", "Learning mode")
        val createDescription = tr("Новый словарь", "New dictionary")
        Row(Modifier.fillMaxWidth().testTag("home.header"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (settings == null) {
                Button(onClick = onMode, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("home.start"), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(tr("▶ Начать", "▶ Start"), maxLines = 1) }
            } else {
                Button(onClick = onContinue, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("home.continue"), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(tr("▶ Учить", "▶ Study"), maxLines = 1) }
            }
            OutlinedButton(onClick = onReview, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("home.review"), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(tr("↻ Повторить", "↻ Review"), maxLines = 1, fontSize = 14.sp) }
            OutlinedButton(onClick = onMode, modifier = Modifier.size(48.dp).testTag("home.learningMode").semantics { contentDescription = modeDescription },
                shape = CircleShape, contentPadding = PaddingValues(0.dp)) { Text("⚙", fontSize = 20.sp) }
            LanguageMenuButton(language, onSelectLanguage)
        }
        DashboardPanels(stats, onDetailedStats)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Словари", "Dictionaries"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).testTag("home.dictionariesHeading"))
            Text("${visibleSets.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onCreate, modifier = Modifier.size(48.dp).testTag("home.createDictionary").semantics { contentDescription = createDescription }) { Text("＋", fontSize = 26.sp) }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("home.list"),
            state = dictionaryListState,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(visibleSets, key = { it.id }) { set ->
                val orderIndex = studyOrder.indexOfFirst { it.setId == set.id }
                val orderEntry = studyOrder.getOrNull(orderIndex)
                SetTile(
                    set = set,
                    modifier = Modifier.fillMaxWidth().testTag("dictionary.tile.${set.id}"),
                    onLearn = { learningChoiceSet = set },
                    learningSessionAvailable = settings != null,
                    onClick = { onOpen(set) },
                    studyEnabled = orderEntry?.enabled,
                    onToggleStudy = { onStudyOrderChange(studyOrder.map {
                        if (it.setId == set.id) it.copy(enabled = !it.enabled) else it
                    }) },
                    canMoveUp = orderIndex > 0,
                    canMoveDown = orderIndex >= 0 && orderIndex < studyOrder.lastIndex,
                    onMove = { direction ->
                        val next = orderIndex + direction
                        if (orderIndex >= 0 && next in studyOrder.indices) {
                            val reordered = studyOrder.toMutableList()
                            reordered.add(next, reordered.removeAt(orderIndex))
                            onStudyOrderChange(reordered)
                        }
                    },
                )
            }
        }
    }
    learningChoiceSet?.let { set -> LearnDictionaryDialog(
        set = set,
        learningAvailable = settings != null && set.cardCount > 0,
        onWords = { learningChoiceSet = null; onLearnSet(set) },
        onAllPhrases = { learningChoiceSet = null; onLearnPhrases(set, false) },
        onNewPhrases = { learningChoiceSet = null; onLearnPhrases(set, true) },
        onReview = { learningChoiceSet = null; onReviewSet(set) },
        dismiss = { learningChoiceSet = null },
        onPrograms = { learningChoiceSet=null; onPrograms(set) },
    ) }
}

@Composable
private fun LearnDictionaryDialog(
    set: CardSet,
    learningAvailable: Boolean,
    onWords: () -> Unit,
    onAllPhrases: () -> Unit,
    onNewPhrases: () -> Unit,
    onReview: () -> Unit,
    dismiss: () -> Unit,
    onPrograms: () -> Unit = {},
) = AlertDialog(
    onDismissRequest = dismiss,
    title = { Text(tr("Учить", "Study")) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(set.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onWords, enabled = learningAvailable, modifier = Modifier.fillMaxWidth()) { Text(tr("Слова", "Words")) }
            Button(onClick = onReview, modifier = Modifier.fillMaxWidth().testTag("learn.reviewWords")) { Text(tr("Повторить слова", "Review words")) }
            Button(onClick = onAllPhrases, enabled = learningAvailable, modifier = Modifier.fillMaxWidth().testTag("learn.allPhrases")) { Text(tr("Все фразы", "All phrases")) }
            Button(onClick = onNewPhrases, enabled = learningAvailable, modifier = Modifier.fillMaxWidth().testTag("learn.newPhrases")) { Text(tr("Новые фразы", "New phrases")) }
            OutlinedButton(onClick=onPrograms,enabled=learningAvailable,modifier=Modifier.fillMaxWidth().testTag("learn.programs")) { Text("Другие тренировки") }
        }
    },
    confirmButton = { TextButton(onClick = dismiss) { Text(tr("Отмена", "Cancel")) } },
)

@Composable
private fun LanguageMenuButton(language: AppLanguage, onSelectLanguage: (AppLanguage) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button(
            onClick = { expanded = true },
            modifier = Modifier.size(48.dp).testTag("home.language"),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp),
        ) {
            MaterialText(if (language == AppLanguage.RUSSIAN) "RU ▾" else "EN ▾", fontSize = 12.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { MaterialText(tr("🇷🇺 Русский", "🇷🇺 Russian")) },
                onClick = { onSelectLanguage(AppLanguage.RUSSIAN); expanded = false },
            )
            DropdownMenuItem(
                text = { MaterialText("🇬🇧 English") },
                onClick = { onSelectLanguage(AppLanguage.ENGLISH); expanded = false },
            )
        }
    }
}

@Composable
internal fun TrainingModePage(
    savedSettings: TrainingSettings?,
    onCancel: () -> Unit,
    onExportProgress: () -> Unit,
    onImportProgress: () -> Unit,
    progressTransferMessage: String?,
    onAudioUnavailable: () -> Unit,
    onApply: (TrainingSettings, Boolean) -> Unit,
) {
    val context = LocalContext.current
    var stackSize by remember(savedSettings) { mutableIntStateOf((savedSettings?.workingStackSize ?: 20).coerceIn(5, 50)) }
    var minimumIntervalHours by remember(savedSettings) { mutableIntStateOf(((savedSettings?.minReviewIntervalMillis ?: 24L * 60 * 60 * 1000) / (60 * 60 * 1000)).toInt().coerceIn(1, 72)) }
    var studyShare by remember(savedSettings?.studyShare) { mutableFloatStateOf(((savedSettings?.studyShare ?: 0.5) * 100).toFloat()) }
    var autoPronounce by remember(savedSettings) { mutableStateOf(savedSettings?.autoPronounce ?: true) }
    var phraseTrainingUserTextsOnly by remember(savedSettings) { mutableStateOf(savedSettings?.phraseTrainingUserTextsOnly ?: false) }
    var skipNewPhrasesWithLearnedWords by remember(savedSettings) {
        mutableStateOf(savedSettings?.skipNewPhrasesWithLearnedWords ?: false)
    }
    var newWordsPerPhrase by remember(savedSettings) { mutableIntStateOf(savedSettings?.newWordsPerPhrase ?: 0) }
    var includeUserPhrasesInMainTraining by remember(savedSettings) { mutableStateOf(savedSettings?.includeUserPhrasesInMainTraining ?: false) }
    var keyboardEnabled by remember(savedSettings) { mutableStateOf(savedSettings?.keyboardExercisesEnabled ?: false) }
    var learnedWordWritingEnabled by remember(savedSettings) { mutableStateOf(savedSettings?.learnedWordWritingEnabled ?: true) }
    var debtDelay by remember(savedSettings) { mutableIntStateOf(savedSettings?.debtDelayMinutes ?: 10) }
    var guidedAfterErrorEnabled by remember(savedSettings) { mutableStateOf(savedSettings?.guidedAfterErrorEnabled ?: true) }
    var difficultLimit by remember(savedSettings) { mutableIntStateOf(savedSettings?.difficultErrorLimit ?: 5) }
    var difficultDelay by remember(savedSettings) { mutableIntStateOf(savedSettings?.difficultDelayHours ?: 1) }
    var matchingDistractors by remember(savedSettings) { mutableIntStateOf(savedSettings?.matchingDistractorPairs ?: 2) }
    var wordCorrectAnswersRequired by remember(savedSettings) { mutableIntStateOf((savedSettings?.wordCorrectAnswersRequired ?: 5).coerceIn(1, 10)) }
    var reviewStartingCorrectAnswers by remember(savedSettings) {
        mutableIntStateOf((savedSettings?.reviewStartingCorrectAnswers ?: 3).coerceIn(0, wordCorrectAnswersRequired - 1))
    }
    var phraseCorrectAnswersRequired by remember(savedSettings) { mutableIntStateOf((savedSettings?.phraseCorrectAnswersRequired ?: 3).coerceIn(1, 10)) }
    var resetRequested by remember { mutableStateOf(false) }
    var matchWordsAfterPhrase by remember(savedSettings) { mutableStateOf(savedSettings?.matchWordsAfterPhrase ?: true) }
    var wordExercisesAfterMatching by remember(savedSettings) { mutableStateOf(savedSettings?.wordExercisesAfterMatching ?: true) }
    var hanziFontMode by remember(savedSettings) { mutableStateOf(savedSettings?.hanziFontMode ?: HanziFontMode.MIXED) }
    var speechWarmupEnabled by remember(savedSettings) { mutableStateOf(savedSettings?.speechWarmupEnabled ?: true) }
    var aiTemplates by remember(savedSettings) { mutableStateOf(savedSettings?.aiPromptTemplates ?: ru.kuzmin.hanzi.training.AiPromptTemplates()) }
    var showAiTemplates by remember { mutableStateOf(false) }
    var confirmProgressImport by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val hasProgress = savedSettings != null
    val editable = !resetRequested
    val voice = rememberChineseSpeech()
    val audioAvailable = if (voice.initialized) voice.engine != null else null
    LaunchedEffect(audioAvailable) {
        if (audioAvailable == false) {
            autoPronounce = false
            onAudioUnavailable()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scrollState).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BackButton(onCancel)
        Text(tr("Режим обучения", "Learning mode"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(tr("Карточек в активном стеке: $stackSize", "Cards in the active stack: $stackSize"), fontWeight = FontWeight.Medium)
        Text(tr("Одновременно находящихся в обучении и повторении", "Learning and review cards available at the same time"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = stackSize.toFloat(),
            onValueChange = { stackSize = it.roundToInt().coerceIn(5, 50) },
            valueRange = 5f..50f,
            steps = 44,
            enabled = editable,
        )
        Text(tr("Новых слов в стеке: ${studyShare.roundToInt()}%", "New words in stack: ${studyShare.roundToInt()}%"), fontWeight = FontWeight.Medium)
        Text(tr("Оставшиеся места займут карточки, готовые к повторению.", "The remaining places are reserved for due reviews."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = studyShare,
            modifier=Modifier.testTag("mode.studyShare"),
            onValueChange = { studyShare = it.roundToInt().toFloat() },
            valueRange = 0f..100f,
            steps = 99,
            enabled = editable,
        )
        Text(tr("Минимальный таймер повторения: ${formatReviewInterval(minimumIntervalHours * 60L * 60 * 1000)}", "Minimum review timer: $minimumIntervalHours h"), fontWeight = FontWeight.Medium)
        Text(tr("На этот срок слово откладывается после первого успешного цикла; при ошибках таймер не станет меньше.", "After the first successful cycle, the word is postponed for this period; errors do not shorten the timer."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = minimumIntervalHours.toFloat(),
            onValueChange = { minimumIntervalHours = it.roundToInt().coerceIn(1, 72) },
            valueRange = 1f..72f,
            steps = 70,
            enabled = editable,
        )
        Text(tr("Правильных ответов подряд для изучения слова: $wordCorrectAnswersRequired", "Consecutive correct answers to learn a word: $wordCorrectAnswersRequired"), fontWeight = FontWeight.Medium)
        Slider(
            value = wordCorrectAnswersRequired.toFloat(),
            onValueChange = {
                wordCorrectAnswersRequired = it.roundToInt().coerceIn(1, 10)
                reviewStartingCorrectAnswers = reviewStartingCorrectAnswers.coerceIn(0, wordCorrectAnswersRequired - 1)
            },
            valueRange = 1f..10f,
            steps = 8,
            enabled = editable,
            modifier = Modifier.testTag("mode.wordCorrectAnswers"),
        )
        Text(tr("Начальный счётчик при повторении слова: $reviewStartingCorrectAnswers", "Starting counter for word reviews: $reviewStartingCorrectAnswers"), fontWeight = FontWeight.Medium)
        Text(tr(
            "Для повторения нужно ещё ${wordCorrectAnswersRequired - reviewStartingCorrectAnswers} правильных ответов подряд. После ошибки счётчик обнуляется. Значение 0 — полный цикл, как для нового слова.",
            "A review needs ${wordCorrectAnswersRequired - reviewStartingCorrectAnswers} more consecutive correct answers. An error resets the counter. Zero means a full cycle, as for a new word.",
        ), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val reviewMaximum = wordCorrectAnswersRequired - 1
        Slider(
            value = reviewStartingCorrectAnswers.toFloat(),
            onValueChange = { reviewStartingCorrectAnswers = it.roundToInt().coerceIn(0, reviewMaximum) },
            valueRange = 0f..reviewMaximum.coerceAtLeast(1).toFloat(),
            steps = (reviewMaximum - 1).coerceAtLeast(0),
            enabled = editable && reviewMaximum > 0,
            modifier = Modifier.testTag("mode.reviewStartingCorrectAnswers"),
        )
        Text(tr("Фраза выучена после полной сборки, если все её слова выучены.", "A phrase is learned after full assembly when all its words are learned."),
            style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Озвучивать слово после ответа", "Pronounce word after answering"), fontWeight = FontWeight.Medium)
                Text(
                    if (audioAvailable == false) tr("Недоступно: установите китайский (упрощённый) голос в Настройки Android → Система → Язык и ввод → Синтез речи.", "Unavailable: install a Chinese (Simplified) voice in Android Settings → System → Languages & input → Text-to-speech output.")
                    else tr("Используется китайский голос, установленный на устройстве", "Uses the Chinese voice installed on the device"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (audioAvailable == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoPronounce, onCheckedChange = { autoPronounce = it }, enabled = editable && audioAvailable == true)
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("При тренировке фраз использовать только фразы текущего словаря", "Use only phrases from the current dictionary in phrase training"), fontWeight = FontWeight.Medium)
                Text(tr("Системные фразы не попадут в режим «Фразы» словаря.", "Bundled phrases will be excluded from a dictionary's Phrases mode."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = phraseTrainingUserTextsOnly, onCheckedChange = { phraseTrainingUserTextsOnly = it }, enabled = editable)
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("В «Новых фразах» пропускать фразы, если все слова выучены",
                "In New Phrases, skip phrases when all their words are learned"),
                modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Switch(checked = skipNewPhrasesWithLearnedWords,
                onCheckedChange = { skipNewPhrasesWithLearnedWords = it }, enabled = editable)
        }
        Text(tr("Число новых слов в упражнениях на фразы: $newWordsPerPhrase",
            "New words per phrase exercise: $newWordsPerPhrase"), fontWeight = FontWeight.Medium)
        Slider(newWordsPerPhrase.toFloat(), { newWordsPerPhrase = it.roundToInt() },
            valueRange = 0f..3f, steps = 2, enabled = editable)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Пользовательские фразы в основных упражнениях", "User phrases in main training"), fontWeight = FontWeight.Medium)
                Text(tr("Для карточек вне HSK пользовательские фразы используются всегда.",
                    "User phrases are always used for user cards outside HSK."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = includeUserPhrasesInMainTraining, onCheckedChange = { includeUserPhrasesInMainTraining = it },
                enabled = editable, modifier = Modifier.testTag("mode.main.user.phrases"))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Упражнения с клавиатурным вводом", modifier = Modifier.weight(1f))
            Switch(checked = keyboardEnabled, onCheckedChange = { keyboardEnabled = it }, enabled = editable)
        }
        if (keyboardEnabled) {
            Text("Добавьте китайский язык (упрощённый, пиньинь) в настройках клавиатуры Android. Например: Настройки → Общие настройки → Клавиатура Samsung → Языки и типы. В Gboard: Настройки → Языки → Добавить клавиатуру. Переключайте язык значком глобуса или пробелом.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)) } },enabled = editable) { Text("Настройки клавиатуры") }
        }
        Text("Ошибок до отложения трудной карточки: $difficultLimit")
        Slider(difficultLimit.toFloat(), { difficultLimit = it.roundToInt() }, valueRange = 3f..10f, steps = 6, enabled = editable)
        Text(tr("Пауза перед закрытием долга: $debtDelay мин", "Delay before debt repair: $debtDelay min"))
        Slider(debtDelay.toFloat(), { debtDelay = it.roundToInt() }, valueRange = 0f..60f, steps = 59, enabled = editable)
        Text("Пауза трудной карточки: $difficultDelay ч")
        Slider(difficultDelay.toFloat(), { difficultDelay = it.roundToInt() }, valueRange = 1f..24f, steps = 22, enabled = editable)
        Text("Отвлекающие пары в сопоставлении: $matchingDistractors")
        Slider(matchingDistractors.toFloat(), { matchingDistractors=it.roundToInt() }, valueRange=1f..7f, steps=5, enabled=editable)
        if (resetRequested) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    tr("После нажатия «Принять» будет очищен весь прогресс: ответы, очередь и таймеры повторения. Словари и карточки останутся без изменений.", "After you tap Apply, all progress will be cleared: answers, queue, and review timers. Dictionaries and cards will remain unchanged."),
                    modifier = Modifier.padding(14.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Прогрев перед озвучиванием (Bluetooth)", "Warm up before speech (Bluetooth)"), modifier = Modifier.weight(1f))
            Switch(checked = speechWarmupEnabled, onCheckedChange = { speechWarmupEnabled = it }, enabled = editable,
                modifier = Modifier.testTag("mode.speech.warmup"))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("После сборки фразы сопоставлять слова и переводы", "Match words and translations after phrase assembly"), modifier = Modifier.weight(1f))
            Switch(checked = matchWordsAfterPhrase, onCheckedChange = { matchWordsAfterPhrase = it }, enabled = editable,
                modifier = Modifier.testTag("mode.match.after.phrase"))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("При изучении фраз: после сопоставления — упражнения по другим словам", "In phrase study: practise other words after matching"), modifier = Modifier.weight(1f))
            Switch(checked = wordExercisesAfterMatching, onCheckedChange = { wordExercisesAfterMatching = it }, enabled = editable,
                modifier = Modifier.testTag("mode.words.after.matching"))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Рисовать иероглифы после выучивания слова", "Practise writing characters after learning a word"), modifier = Modifier.weight(1f))
            Switch(checked = learnedWordWritingEnabled, onCheckedChange = { learnedWordWritingEnabled = it }, enabled = editable,
                modifier = Modifier.testTag("mode.learned.word.writing"))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Обучающие упражнения после ошибок", "Guided practice after mistakes"), modifier = Modifier.weight(1f))
            Switch(checked = guidedAfterErrorEnabled, onCheckedChange = { guidedAfterErrorEnabled = it }, enabled = editable,
                modifier = Modifier.testTag("mode.guided.after.error"))
        }
        Text(tr("Начертание иероглифов в упражнениях со словами", "Chinese character style in word exercises"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HanziFontMode.entries.forEach { mode ->
                OutlinedButton(onClick = { hanziFontMode = mode }, enabled = editable,
                    modifier = Modifier.weight(1f).testTag("mode.hanziFont.${mode.name}"),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor =
                        if (hanziFontMode == mode) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)) {
                    Text(when (mode) {
                        HanziFontMode.PRINTED -> tr("Печатный", "Printed")
                        HanziFontMode.HANDWRITTEN -> tr("Рукописный", "Handwritten")
                        HanziFontMode.MIXED -> tr("Чередовать", "Mixed")
                    }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(tr("При чередовании новое слово сначала показывается печатным. Фразы сохраняют печатное начертание.",
            "In mixed mode, new words start in print. Phrases keep their printed style."), style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                onApply(
                    TrainingSettings(
                        0, stackSize, autoPronounce, minimumIntervalHours * 60L * 60 * 1000,
                        studyShare / 100.0, phraseTrainingUserTextsOnly,
                        wordCorrectAnswersRequired, phraseCorrectAnswersRequired, reviewStartingCorrectAnswers,
                        matchWordsAfterPhrase,
                        speechWarmupEnabled,
                        wordExercisesAfterMatching,
                        hanziFontMode,
                        aiTemplates,
                        savedSettings?.dailyCorrectGoal ?: 200,
                        includeUserPhrasesInMainTraining,
                        keyboardEnabled, difficultLimit, difficultDelay, matchingDistractors, learnedWordWritingEnabled, guidedAfterErrorEnabled, debtDelay,
                        skipNewPhrasesWithLearnedWords = skipNewPhrasesWithLearnedWords,
                        newWordsPerPhrase = newWordsPerPhrase,
                    ),
                    resetRequested,
                )
            },
            enabled = true,
            modifier = Modifier.fillMaxWidth().testTag("mode.apply"),
        ) { Text("Принять") }
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().testTag("mode.cancel")) { Text("Отменить") }
        OutlinedButton(
            onClick = { resetRequested = true },
            enabled = hasProgress && !resetRequested,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text("Сбросить прогресс") }
        HorizontalDivider()
        OutlinedButton(onClick = { showAiTemplates = !showAiTemplates }, modifier = Modifier.fillMaxWidth().testTag("mode.aiTemplates")) {
            Text(tr("Промпты для ИИ", "AI prompts"))
        }
        if (showAiTemplates) {
            Text(tr("{expressions} заменяется выражениями задания. Если убрать метку, выражения добавятся в конец. Изменения сохраняются кнопкой «Принять».",
                "{expressions} is replaced with the exercise expressions. Without it, expressions are appended. Save with Apply."), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(aiTemplates.explain, { aiTemplates = aiTemplates.copy(explain = it) },
                label = { Text(tr("Пояснить выражение", "Explain expression")) }, minLines = 4, maxLines = 8,
                modifier = Modifier.fillMaxWidth().testTag("mode.aiExplain"), enabled = editable)
            OutlinedTextField(aiTemplates.check, { aiTemplates = aiTemplates.copy(check = it) },
                label = { Text(tr("Проверить перевод", "Check translation")) }, minLines = 4, maxLines = 8,
                modifier = Modifier.fillMaxWidth().testTag("mode.aiCheck"), enabled = editable)
            OutlinedTextField(aiTemplates.error, { aiTemplates = aiTemplates.copy(error = it) },
                label={ Text("В чём ошибка") },minLines=4,maxLines=8,modifier=Modifier.fillMaxWidth().testTag("mode.aiError"),enabled=editable)
            OutlinedTextField(aiTemplates.memory, { aiTemplates = aiTemplates.copy(memory = it) },
                label={ Text("Как запомнить") },minLines=4,maxLines=8,modifier=Modifier.fillMaxWidth().testTag("mode.aiMemory"),enabled=editable)
            Text("Теги своих промптов: {hanzi} — иероглифы, {pinyin} — пиньинь, {translation} — перевод, {phrase} — фраза, {phrase_pinyin}, {phrase_translation}, {exercise} — тип упражнения, {question} — задание, {options} — варианты, {user_answer}, {correct_answer}, {answer_context} — результат, {expressions} — выражения.", style = MaterialTheme.typography.bodySmall)
            aiTemplates.custom.forEachIndexed { index, item ->
                fun update(value: ru.kuzmin.hanzi.training.CustomAiPrompt) {
                    aiTemplates = aiTemplates.copy(custom = aiTemplates.custom.toMutableList().also { it[index] = value })
                }
                OutlinedTextField(item.title, { update(item.copy(title = it)) }, label = { Text("Название пункта AI") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = editable)
                OutlinedTextField(item.template, { update(item.copy(template = it)) }, label = { Text("Промпт") },
                    minLines = 3, modifier = Modifier.fillMaxWidth(), enabled = editable)
                TextButton(onClick = { aiTemplates = aiTemplates.copy(custom = aiTemplates.custom.filterIndexed { i,_ -> i != index }) }, enabled = editable) { Text("Удалить пункт") }
            }
            OutlinedButton(onClick = { aiTemplates = aiTemplates.copy(custom = aiTemplates.custom + ru.kuzmin.hanzi.training.CustomAiPrompt("", "")) },
                enabled = editable, modifier = Modifier.fillMaxWidth()) { Text("Добавить пункт AI") }
            TextButton(onClick = { aiTemplates = ru.kuzmin.hanzi.training.AiPromptTemplates(custom = aiTemplates.custom) }, enabled = editable) {
                Text(tr("Вернуть исходные промпты", "Restore default prompts"))
            }
        }
        HorizontalDivider()
        Text(
            tr("Резервная копия прогресса", "Progress backup"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            tr("Резервная копия сохраняется в ZIP-архиве с JSON. Импорт поддерживает ZIP и прежние JSON-файлы: словари, карточки, очереди, таймеры, настройки и историю ответов.", "The backup is a ZIP archive containing JSON. Import supports ZIP and older JSON files: dictionaries, cards, queues, timers, settings, and answer history."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        progressTransferMessage?.let { message ->
            Text(
                message,
                color = if (message.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedButton(onClick = onExportProgress, modifier = Modifier.fillMaxWidth()) { Text(tr("Экспорт прогресса", "Export progress")) }
        OutlinedButton(
            onClick = { confirmProgressImport = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text(tr("Импорт прогресса", "Import progress")) }
    }
    if (confirmProgressImport) {
        AlertDialog(
            onDismissRequest = { confirmProgressImport = false },
            title = { Text(tr("Заменить текущий прогресс?", "Replace current progress?")) },
            text = { Text(tr("Текущие словари, очередь, таймеры, настройки и история ответов будут заменены данными из выбранного файла.", "Current dictionaries, queues, timers, settings, and answer history will be replaced by the selected file.")) },
            confirmButton = {
                Button(onClick = {
                    confirmProgressImport = false
                    onImportProgress()
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(tr("Выбрать файл", "Choose file"))
                }
            },
            dismissButton = { TextButton(onClick = { confirmProgressImport = false }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

@Composable
private fun DashboardPanels(stats: DashboardStats, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DashboardPanel(tr("Сегодня", "Today"), Modifier.weight(1f).testTag("home.stats.today"), onOpen) {
            Text(tr("Ответов: ${stats.todayCorrect}/${stats.today.exercises}", "Answers: ${stats.todayCorrect}/${stats.today.exercises}"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.testTag("home.stats.today.answers"))
            Text(tr("Выучено: ${stats.todayTimersStarted}", "Learned: ${stats.todayTimersStarted}"), style = MaterialTheme.typography.labelSmall)
            Text(tr("Повтор: ${stats.todayTimersExpired}+${stats.todayTimersRemaining}", "Review: ${stats.todayTimersExpired}+${stats.todayTimersRemaining}"), style = MaterialTheme.typography.labelSmall)
        }
        DashboardPanel(tr("30 дней", "30 days"), Modifier.weight(1f).testTag("home.stats.month"), onOpen) {
            val growth = stats.monthTimersStarted - stats.monthTimersExpired
            val signed = if (growth >= 0) "+$growth" else growth.toString()
            DashboardSingleLine(tr("Прогресс: $signed", "Progress: $signed"))
            DashboardSingleLine(tr("Среднее: ${formatDaily(stats.monthTimersStarted, 30)} в день", "Average: ${formatDaily(stats.monthTimersStarted, 30)} per day"))
            DashboardSingleLine(tr("Новых: ${stats.monthNewLearned}", "New: ${stats.monthNewLearned}"))
        }
        DashboardPanel(tr("Словарь", "Vocabulary"), Modifier.weight(1f).testTag("home.stats.words"), onOpen) {
            Text(tr("Выучено: ${stats.currentlyLearned}", "Learned: ${stats.currentlyLearned}"), style = MaterialTheme.typography.labelSmall)
            Text(tr("Учатся: ${stats.currentlyLearned + stats.currentlyLearning + stats.dueForReview}", "Studied: ${stats.currentlyLearned + stats.currentlyLearning + stats.dueForReview}"), style = MaterialTheme.typography.labelSmall)
            val hskPercent = if (stats.hskTotal == 0) 0.0 else 100.0 * stats.hskLearned / stats.hskTotal
            val hskDisplay = String.format(Locale.getDefault(), "%.2f", hskPercent)
            Text(when {
                stats.hskLevel<0 -> tr("HSK не выбраны", "No HSK selected")
                stats.hskLevel==0 -> tr("HSK: всё выучено", "HSK: all learned")
                else -> "HSK-${stats.hskLevel} $hskDisplay%"
            }, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DashboardSingleLine(text: String) {
    var size by remember(text) { mutableStateOf(11f) }
    MaterialText(text, style = MaterialTheme.typography.labelSmall, fontSize = size.sp, maxLines = 1,
        onTextLayout = { if (it.hasVisualOverflow && size > 7f) size = (size - 0.5f).coerceAtLeast(7f) })
}

@Composable
private fun DashboardPanel(title: String, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
internal fun DetailedStatisticsDialog(stats: DetailedLearningStats, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Подробная статистика", "Detailed statistics")) },
        text = {
            Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PeriodStatisticsSection(tr("Сегодня", "Today"), stats.today)
                val review = stats.dailyReview
                Text(tr("Прогресс дня: ${review.learned}/${review.total}", "Daily progress: ${review.learned}/${review.total}"),
                    fontWeight = FontWeight.Medium)
                Text(tr("Выучено сегодня: ${review.learned}", "Learned today: ${review.learned}"))
                Text(tr("По таймеру сегодня: ${review.scheduledTotal} (истекло: ${review.expired}, ожидается: ${review.pending})",
                    "Scheduled today: ${review.scheduledTotal} (expired: ${review.expired}, remaining: ${review.pending})"))
                Text(tr("Досрочно из-за ошибок: ${review.earlyErrors}", "Ended early due to errors: ${review.earlyErrors}"))
                if (review.earlyOther > 0) Text(tr("Другие досрочные переходы: ${review.earlyOther}",
                    "Other early returns: ${review.earlyOther}"))
                Text(tr("Одна карточка в общем числе учитывается один раз, даже если попадает в несколько групп.",
                    "Each card is counted once in the total, even if it belongs to multiple groups."),
                    style = MaterialTheme.typography.bodySmall)
                Text(tr("Завтра по таймеру: ${review.tomorrow}", "Scheduled for tomorrow: ${review.tomorrow}"))
                HorizontalDivider(); PeriodStatisticsSection(tr("7 дней", "7 days"), stats.week, true)
                HorizontalDivider(); PeriodStatisticsSection(tr("30 дней", "30 days"), stats.month, true)
                HorizontalDivider(); PeriodStatisticsSection(tr("За всё время", "All time"), stats.allTime)
                HorizontalDivider()
                Text(tr("Словари", "Dictionaries"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                stats.byDictionary.forEach { dictionary ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(dictionary.name, fontWeight = FontWeight.Medium)
                            Text(tr("Упражнений: ${dictionary.exercises}; верно: ${dictionary.correct}; ошибок: ${dictionary.errors}; точность: ${percentage(dictionary.correct, dictionary.exercises)}%", "Exercises: ${dictionary.exercises}; correct: ${dictionary.correct}; errors: ${dictionary.errors}; accuracy: ${percentage(dictionary.correct, dictionary.exercises)}%"), style = MaterialTheme.typography.bodySmall)
                            Text(tr("Новых: ${dictionary.newCards}; выучено: ${dictionary.learnedCards}; успешных повторений: ${dictionary.successfulReviews}", "New: ${dictionary.newCards}; learned: ${dictionary.learnedCards}; successful reviews: ${dictionary.successfulReviews}"), style = MaterialTheme.typography.bodySmall)
                            Text(tr("Очередь — новые: ${dictionary.newQueue}, изучаются: ${dictionary.learning}, ждут: ${dictionary.waiting}, доступны: ${dictionary.due}", "Queue — new: ${dictionary.newQueue}, learning: ${dictionary.learning}, waiting: ${dictionary.waiting}, due: ${dictionary.due}"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                HorizontalDivider()
                Text(tr("Упражнения", "Exercises"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (stats.exerciseStats.isEmpty()) Text(tr("Ответов пока нет", "No answers yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                stats.exerciseStats.forEach { item ->
                    val title = ExerciseType.entries.firstOrNull { it.name == item.exerciseType }?.title
                        ?: if (item.exerciseType == "CHOICE_CONFUSION") tr("Перепутанное слово", "Confused word") else item.exerciseType
                    Text("$title: ${item.correct + item.errors} (${tr("верно", "correct")} ${item.correct}, ${tr("ошибок", "errors")} ${item.errors}, ${percentage(item.correct, item.correct + item.errors)}%)", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text(tr("Сложности за 30 дней", "Difficulties over 30 days"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (stats.difficultCards.isEmpty()) Text(tr("Ошибок за этот период нет", "No errors in this period"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                stats.difficultCards.forEach { item -> Text("${displayHanzi(item.card.hanzi)} — ${item.card.translation}: ${tr("ошибок", "errors")} ${item.errors} ${tr("из", "of")} ${item.attempts}", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(tr("Закрыть", "Close")) } },
    )
}

@Composable
private fun PeriodStatisticsSection(title: String, value: PeriodLearningStats, showAverage: Boolean = false) {
    val accuracy = percentage(value.correct, value.exercises)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        Text(tr("Ответов: ${value.exercises}", "Answers: ${value.exercises}"))
        Text(tr("Верно: ${value.correct}; ошибок: ${value.errors}; точность: $accuracy%", "Correct: ${value.correct}; errors: ${value.errors}; accuracy: $accuracy%"))
        Text(tr("Новых карточек: ${value.newCards}; из них выучено: ${value.learnedFromNewCards}", "New cards: ${value.newCards}; learned among them: ${value.learnedFromNewCards}"))
        Text(tr("Выучено всего: ${value.learnedCards}; успешных повторений: ${value.successfulReviews}", "Learned total: ${value.learnedCards}; successful reviews: ${value.successfulReviews}"))
        if (showAverage) Text(tr("Среднее за день (${value.dayCount} дн.): ${formatDaily(value.exercises, value.dayCount)} ответов, ${formatDaily(value.newCards, value.dayCount)} новых, ${formatDaily(value.learnedCards, value.dayCount)} выучено, ${formatDaily(value.successfulReviews, value.dayCount)} повторений", "Daily average (${value.dayCount} days): ${formatDaily(value.exercises, value.dayCount)} answers, ${formatDaily(value.newCards, value.dayCount)} new, ${formatDaily(value.learnedCards, value.dayCount)} learned, ${formatDaily(value.successfulReviews, value.dayCount)} reviews"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun percentage(correct: Int, total: Int): Int = if (total == 0) 0 else correct * 100 / total
private fun formatDaily(value: Int, days: Int): String = String.format(Locale.US, "%.1f", value.toDouble() / days.coerceAtLeast(1))

@Composable
private fun SetTile(
    set: CardSet,
    modifier: Modifier,
    onLearn: () -> Unit,
    learningSessionAvailable: Boolean,
    onClick: () -> Unit,
    studyEnabled: Boolean?,
    onToggleStudy: () -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
) {
    // A mastered card has no active timer, but it is still an introduced and
    // learned card.  It must not look like an untouched, grey card.
    val learnedPercent = if (set.cardCount == 0) 0 else set.learnedCards * 100 / set.cardCount
    val inRotationFraction = if (set.cardCount == 0) 0f else (set.trainingCards + set.learnedCards).toFloat() / set.cardCount
    val learnedFraction = if (set.cardCount == 0) 0f else set.learnedCards.toFloat() / set.cardCount
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(124.dp)
            .clip(shape)
            .background(Color(0xFF5D636D))
            .clickable(onClick = onClick),
    ) {
        // Grey means not yet selected for learning. Yellow is a card currently
        // being learned (including a due review); green is learned, either on
        // a future review timer or already mastered.
        Box(Modifier.fillMaxHeight().fillMaxWidth(inRotationFraction).background(Color(0xFFE8AD2C)))
        Box(Modifier.fillMaxHeight().fillMaxWidth(learnedFraction).background(Color(0xFF25986D)))
        Column(Modifier.fillMaxSize().padding(start = 18.dp, end = if (studyEnabled == null) 18.dp else 48.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (set.name == "Extra") tr("Общий", "General") else set.name, modifier = Modifier.weight(1f),
                    color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (studyEnabled != null) {
                    val description = if (studyEnabled) tr("Исключить из общего обучения", "Exclude from general study")
                        else tr("Включить в общее обучение", "Include in general study")
                    IconButton(onClick = onToggleStudy, modifier = Modifier.size(36.dp)
                        .testTag("dictionary.enabled.${set.id}").semantics { contentDescription = description }) {
                        Text(if (studyEnabled) "✓" else "○", color = Color.White, fontSize = 21.sp)
                    }
                }
            }
            Text("${set.cardCount} ${pluralNoun(set.cardCount, "слово", "слова", "слов", "word", "words")} (${set.introducedCards} / ${set.learnedCards})", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("$learnedPercent% выучено", "$learnedPercent% learned"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (set.name != "Extra") Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = onLearn,
                        enabled = set.cardCount > 0 && learningSessionAvailable,
                        modifier = Modifier.height(32.dp).testTag("dictionary.learn.${set.id}"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.24f), contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
                    ) { Text(tr("Учить", "Study")) }
                }
            }
        }
        if (studyEnabled != null) Column(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val up = tr("Переместить словарь вверх", "Move dictionary up")
            val down = tr("Переместить словарь вниз", "Move dictionary down")
            IconButton(onClick = { onMove(-1) }, enabled = canMoveUp,
                modifier = Modifier.size(42.dp).testTag("dictionary.up.${set.id}").semantics { contentDescription = up }) {
                Text("▲", color = Color.White.copy(alpha = if (canMoveUp) 1f else 0.35f), fontSize = 20.sp)
            }
            IconButton(onClick = { onMove(1) }, enabled = canMoveDown,
                modifier = Modifier.size(42.dp).testTag("dictionary.down.${set.id}").semantics { contentDescription = down }) {
                Text("▼", color = Color.White.copy(alpha = if (canMoveDown) 1f else 0.35f), fontSize = 20.sp)
            }
        }
    }
}
