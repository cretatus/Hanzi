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

class MainActivity : ComponentActivity() {
    private val appClock = SwitchableTrainingClock()
    private lateinit var database: HanziDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        database = HanziDatabase(applicationContext, appClock)
        setContent { HanziTheme { HanziApp(database, appClock) } }
    }

    /** Test-only entry points used by the isolated `uiTest` application. */
    fun useVirtualTimeForUiTest(startMillis: Long) = appClock.useVirtualTime(startMillis)
    fun advanceVirtualTimeForUiTest(millis: Long) = appClock.advanceVirtualTimeBy(millis)
    fun virtualNowForUiTest(): Long = appClock.nowMillis()
    fun resetTrainingForUiTest() = database.resetTrainingProgress()
}

private enum class Screen { HOME, MODE, SET, CARDS, PHRASES, WRITING, TRAINING, RESULT, STUDY }
internal enum class LocalTrainingMode { WORDS, PHRASES, NEW_PHRASES }

/** One item in a transient dictionary phrase session. */
private data class PhraseQueueEntry(val phraseId: Long, val cardId: Long)

private data class PhraseAvailabilityRefresh(
    val vocabulary: PhraseVocabulary,
    val cards: List<HanziCard>,
    val queue: List<PhraseQueueEntry>,
)

private fun availablePhraseEntries(phrases: List<DictionaryPhrase>, vocabulary: PhraseVocabulary,
    cards: List<HanziCard>): List<PhraseQueueEntry> {
    val ranks = cards.mapIndexed { index, card -> card.id to index }.toMap()
    val byId = cards.associateBy { it.id }
    val keys = phrases.associate { it.id to phraseContentKey(it.content) }
    return phrases.asSequence()
        .mapNotNull { phrase -> phrase.linkedCardIds.filter { it in ranks &&
            ru.kuzmin.hanzi.training.phraseAssemblyAvailableForCard(phrase, vocabulary, byId.getValue(it)) }
            .minByOrNull { ranks.getValue(it) }?.let { PhraseQueueEntry(phrase.id, it) } }
        .distinctBy { keys.getValue(it.phraseId) }.toList()
}

private data class TrainingAdvance(
    val states: Map<Long, ru.kuzmin.hanzi.training.ScheduledCard>,
    val activeIds: List<Long>,
    val round: List<Long>,
    val exerciseType: ExerciseType,
    val correctStreak: Int,
    val deferredFailedExercises: Map<Long, ExerciseType>,
    val phraseQueue: List<PhraseQueueEntry>? = null,
    val cards: List<HanziCard>? = null,
    val phraseMatchingCards: List<HanziCard> = emptyList(),
    val phraseMatchingSkippedIds: List<Long> = emptyList(),
    val phraseMatchingRequiredIds: List<Long> = emptyList(),
)

private enum class CardManagementAction { RETURN_TO_DICTIONARY, REVIEW_IN_EIGHT_DAYS, REVIEW_IN_THIRTY_TWO_DAYS }

private data class CardDraft(
    val hanzi: String,
    val pinyin: String,
    val translation: String,
    val translationEnglish: String,
    val note: String,
    val partOfSpeech: String,
    val replacingCardId: Long? = null,
)

private data class TextImportResult(
    val recognizedOccurrences: Int,
    val recognizedCards: List<HanziCard>,
    val unknownFragments: List<String>,
    val recognisedPhrases: List<ImportedTextPhrase> = emptyList(),
    val importedPhraseCount: Int = 0,
)

/**
 * Shows the learner's sentence after checking it. Adjacent fragments belong
 * together when their visible words form a correct pair; repeated words are
 * interchangeable. Exact positions are green; correct preceding joins are bold.
 */
internal fun sentenceOrderAnswerText(
    tokens: List<String>,
    availableTokens: List<String>,
    correctAnswer: String,
    sourceText: String = correctAnswer,
): AnnotatedString = buildAnnotatedString {
    val correctJoins = sentenceOrderCorrectJoins(tokens, availableTokens, correctAnswer)
    val separators = sentenceOrderSeparators(sourceText, availableTokens.map { it.substringAfter('|') })
    tokens.forEachIndexed { index, token ->
        append(separators.getOrElse(index) { "" })
        val linkedToCorrectNeighbour = if (index == 0) token.substringAfter('|') == availableTokens.firstOrNull()?.substringAfter('|')
            else correctJoins[index - 1]
        val rightPosition = token.substringAfter('|') == availableTokens.getOrNull(index)?.substringAfter('|')
        pushStyle(SpanStyle(color = if (rightPosition) Color(0xFF18733B) else Color.Unspecified,
            fontWeight = if (linkedToCorrectNeighbour) FontWeight.Bold else FontWeight.Normal))
        append(token.substringAfter('|'))
        pop()
    }
    append(separators.lastOrNull().orEmpty())
}

/**
 * Temporary preview mode for the seven phrase-based HSK exercises.  It is
 * It is deliberately a temporary switch: turn it off when the "all words
 * answered correctly" gate is ready for normal rotation.
 */
private const val CONTEXT_EXERCISES_DEBUG_MODE = false

/**
 * Routes all fixed labels through the selected UI language. It intentionally
 * falls back to the original Russian text until a future language provides a
 * translation, so partial translation data cannot make the UI unreadable.
 */
@Composable
private fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    fontFamily: FontFamily? = null,
) {
    MaterialText(
        text = styledHanzi(translateFixedUiText(LocalAppLanguage.current, text), fontFamily),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        textAlign = textAlign,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
private fun pluralNoun(
    count: Int,
    russianOne: String,
    russianFew: String,
    russianMany: String,
    englishOne: String,
    englishMany: String,
): String = when (LocalAppLanguage.current) {
    AppLanguage.ENGLISH -> if (count == 1) englishOne else englishMany
    AppLanguage.RUSSIAN -> when {
        count % 100 in 11..14 -> russianMany
        count % 10 == 1 -> russianOne
        count % 10 in 2..4 -> russianFew
        else -> russianMany
    }
}

@Composable
internal fun HanziApp(db: HanziDatabase, clock: ru.kuzmin.hanzi.training.TrainingClock) {
    // Owned by the app, not Home: navigating away must not discard scroll.
    // rememberLazyListState also restores index/offset after activity recreation.
    val dictionaryListState = rememberLazyListState()
    var sets by remember { mutableStateOf(db.getSets()) }
    var studyOrder by remember { mutableStateOf(db.getStudyOrder()) }
    var dashboard by remember { mutableStateOf(db.getDashboardStats()) }
    var selected by remember { mutableStateOf<CardSet?>(null) }
    var cards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    var result by remember { mutableStateOf<TrainingSummary?>(null) }
    var newSet by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<HanziCard?>(null) }
    var cardDialog by remember { mutableStateOf(false) }
    var cardEditError by remember { mutableStateOf<String?>(null) }
    var importer by remember { mutableStateOf(false) }
    var cardExportSetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var cardTransferMessage by remember { mutableStateOf<String?>(null) }
    var textImporter by remember { mutableStateOf(false) }
    var phraseImporter by remember { mutableStateOf(false) }
    var setNameEditor by remember { mutableStateOf(false) }
    var cardConflictCandidates by remember { mutableStateOf(emptyList<HanziCard>()) }
    var pendingCardDraft by remember { mutableStateOf<CardDraft?>(null) }
    var trainingSettings by remember { mutableStateOf(db.getTrainingSettings()) }
    var trainingCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var voluntaryReview by remember { mutableStateOf(false) }
    // A dictionary session is deliberately transient: only card progress is shared
    // with the main programme, never its current round or stack composition.
    var localTrainingSet by remember { mutableStateOf<CardSet?>(null) }
    var localTrainingMode by remember { mutableStateOf(LocalTrainingMode.WORDS) }
    var localTrainingPhrases by remember { mutableStateOf(emptyList<DictionaryPhrase>()) }
    var localPhraseKnownCards by remember { mutableStateOf(PhraseVocabulary()) }
    var phrases by remember { mutableStateOf(emptyList<DictionaryPhrase>()) }
    var phraseEditor by remember { mutableStateOf<DictionaryPhrase?>(null) }
    var phraseDialog by remember { mutableStateOf(false) }
    var deleteSetDialog by remember { mutableStateOf(false) }
    var appLanguage by remember { mutableStateOf(db.getApplicationLanguage()) }
    val learningUserSetId: Long? = null // Legacy parameter; the curriculum now owns all dictionary priorities.
    var progressTransferMessage by remember { mutableStateOf<String?>(null) }
    var progressExportInProgress by remember { mutableStateOf(false) }
    var cardInfo by remember { mutableStateOf<HanziCard?>(null) }
    var cardInfoRevision by remember { mutableIntStateOf(0) }
    var phraseInfo by remember { mutableStateOf<DictionaryPhrase?>(null) }
    var detailedStatsOpen by remember { mutableStateOf(false) }
    var phraseTrainingCompletionMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun reloadSets() {
        sets = db.getSets()
        studyOrder = db.getStudyOrder()
        dashboard = db.getDashboardStats()
        trainingSettings = db.getTrainingSettings()
    }
    fun openSet(set: CardSet) { selected = set; cards = db.getBrowseCards(set.id, appLanguage.code); phrases = db.getBrowsePhrases(set.id, appLanguage.code); screen = Screen.SET }
    fun leaveSet() {
        selected = null
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        // Exporting a large backup reads the database on a worker thread.  Do not
        // synchronously reload dashboard data on the main thread at the same time:
        // the Back button must always leave this screen immediately.
        if (!progressExportInProgress) reloadSets()
        screen = Screen.HOME
    }
    fun openTraining(settings: TrainingSettings) {
        voluntaryReview = false
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        trainingCards = db.getTrainingCards(settings.firstLearningHskLevel, appLanguage.code, learningUserSetId)
        screen = Screen.TRAINING
    }
    fun openLocalTraining(set: CardSet, settings: TrainingSettings) {
        voluntaryReview = false
        localTrainingSet = set
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        trainingCards = db.getLocalTrainingCards(set.id, appLanguage.code)
        screen = Screen.TRAINING
    }
    fun openPhraseTraining(set: CardSet, settings: TrainingSettings, newOnly: Boolean = false) {
        voluntaryReview = false
        scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                // Choose one stable representative BEFORE applying New phrases thresholds:
                // an unfinished legacy duplicate must not reappear after its twin is learned.
                val uniquePhrases = uniquePhrasesByContent(db.getPhraseTrainingPhrases(
                    set.id, appLanguage.code, settings.phraseTrainingUserTextsOnly,
                ), preferredSetId = set.id)
                val phrasePool = if (newOnly) {
                    val learned = db.getLearnedPhraseIds(uniquePhrases.map { it.id })
                    uniquePhrases.filter { it.id !in learned }
                } else uniquePhrases
                val vocabulary = PhraseVocabulary(db.getKnownPhraseCards(
                    settings.firstLearningHskLevel, emptySet(), appLanguage.code,
                ).map { it.hanzi })
                val cardsById = db.getPhraseTrainingCards(
                    set.id, appLanguage.code, settings.phraseTrainingUserTextsOnly,
                ).associateBy { it.id }
                val eligibleCardIds = mutableSetOf<Long>()
                // Segment once per phrase, not once per linked card. The same
                // vocabulary (including successful/failed results) enters the UI.
                phrasePool.forEach { phrase ->
                    val words = phraseAssemblyWords(phrase, vocabulary).orEmpty()
                    if (words.size >= 2) {
                        phrase.linkedCardIds.forEach { id ->
                            val card = cardsById[id]
                            if (card != null && phraseOrderWords(phrase, vocabulary, card).orEmpty().size >= 2) {
                                eligibleCardIds += id
                            }
                        }
                    }
                }
                Triple(phrasePool, vocabulary, cardsById.values.filter { it.id in eligibleCardIds })
            }
            localTrainingSet = set
            localTrainingMode = if (newOnly) LocalTrainingMode.NEW_PHRASES else LocalTrainingMode.PHRASES
            localTrainingPhrases = prepared.first
            localPhraseKnownCards = prepared.second
            trainingCards = prepared.third
            screen = Screen.TRAINING
        }
    }
    fun openReview(set: CardSet? = null) {
        val ids = db.getVoluntaryReviewCardIds(set?.id)
        val byId = db.getCardsByIds(ids, appLanguage.code).associateBy { it.id }
        trainingCards = ids.mapNotNull(byId::get)
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        voluntaryReview = true
        if (trainingSettings == null) trainingSettings = TrainingSettings(0, 20)
        screen = Screen.TRAINING
    }
    fun goBack() {
        when (screen) {
            Screen.CARDS, Screen.PHRASES, Screen.WRITING, Screen.STUDY -> screen = Screen.SET
            Screen.HOME -> Unit
            else -> leaveSet()
        }
    }
    val exportCardsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val setId = cardExportSetId
        cardExportSetId = null
        if (uri != null && setId != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val csv = db.exportCardListCsv(setId)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(csv) }
                        ?: error("Не удалось открыть выбранный файл.")
                }
                cardTransferMessage = "Карточки экспортированы в CSV-файл."
            } catch (error: Exception) {
                Log.e("HanziCards", "Could not export cards", error)
                cardTransferMessage = "Не удалось экспортировать карточки."
            }
        }
    }
    val exportProgressLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) {
            progressExportInProgress = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { db.exportProgressSnapshot() }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { writeProgressArchive(it, snapshot) }
                        ?: error("Не удалось открыть выбранный файл.")
                }
                progressTransferMessage = "Прогресс экспортирован в ZIP-архив."
            } catch (error: Exception) {
                Log.e("HanziProgress", "Could not export progress", error)
                progressTransferMessage = "Не удалось экспортировать прогресс."
            } finally {
                progressExportInProgress = false
            }
        }
    }
    val importProgressLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val snapshot = context.contentResolver.openInputStream(uri)?.use { readProgressBackup(it) }
                        ?: error("Не удалось открыть выбранный файл.")
                    db.importProgressSnapshot(snapshot)
                }
                appLanguage = db.getApplicationLanguage()
                selected = null
                cards = emptyList()
                phrases = emptyList()
                trainingCards = emptyList()
                reloadSets()
                screen = Screen.MODE
                progressTransferMessage = "Прогресс восстановлен из файла."
            } catch (error: Exception) {
                Log.e("HanziProgress", "Could not import progress", error)
                progressTransferMessage = error.message ?: "Не удалось импортировать прогресс."
            }
        }
    }

    BackHandler(enabled = screen != Screen.HOME) { goBack() }

    CompositionLocalProvider(LocalAppLanguage provides appLanguage) {
    Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) {
        when (screen) {
            Screen.HOME -> Home(
                sets, dashboard, trainingSettings, ::openSet, { newSet = true },
                { screen = Screen.MODE }, { trainingSettings?.let(::openTraining) },
                { detailedStatsOpen = true },
                { set -> trainingSettings?.let { openLocalTraining(set, it) } },
                { set, newOnly -> trainingSettings?.let { openPhraseTraining(set, it, newOnly) } },
                appLanguage, { language ->
                    db.setApplicationLanguage(language)
                    appLanguage = language
                    selected?.let { cards = db.getBrowseCards(it.id, language.code) }
                    selected?.let { phrases = db.getBrowsePhrases(it.id, language.code) }
                    trainingSettings?.let { trainingCards = db.getTrainingCards(it.firstLearningHskLevel, language.code, learningUserSetId) }
                },
                dictionaryListState,
                onReview = { openReview() },
                onReviewSet = { openReview(it) },
                onPrograms = { set -> openSet(set); screen=Screen.STUDY },
                studyOrder = studyOrder,
                onStudyOrderChange = { order ->
                    db.saveStudyOrder(order)
                    studyOrder = db.getStudyOrder()
                    dashboard = db.getDashboardStats()
                },
            )
            Screen.STUDY -> selected?.let { set -> trainingSettings?.let { settings ->
                StudyHub(db,set,settings) { reloadSets(); cards=db.getBrowseCards(set.id,appLanguage.code); phrases=db.getBrowsePhrases(set.id,appLanguage.code); screen=Screen.SET }
            } ?: Column(Modifier.padding(20.dp)) {
                Text("Сначала настройте режим обучения")
                Button(onClick={ screen=Screen.MODE }) { Text("Режим обучения") }
            } }
            Screen.MODE -> TrainingModePage(
                savedSettings = trainingSettings,
                onCancel = ::leaveSet,
                onExportProgress = {
                    progressExportInProgress = true
                    exportProgressLauncher.launch("hanzi-progress.zip")
                },
                onImportProgress = { importProgressLauncher.launch(arrayOf("application/json", "text/plain", "application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                progressTransferMessage = progressTransferMessage,
                onAudioUnavailable = {
                    trainingSettings?.takeIf { it.autoPronounce }?.let { settings ->
                        val disabled = settings.copy(autoPronounce = false)
                        db.saveTrainingSettings(disabled)
                        trainingSettings = disabled
                    }
                },
                onApply = { settings, resetRequested ->
                    if (resetRequested) {
                        db.resetTrainingProgress()
                        reloadSets()
                        screen = Screen.HOME
                    } else {
                        db.withAnswerTransaction {
                            db.saveTrainingSettings(settings)
                        }
                        trainingSettings = settings
                        leaveSet()
                    }
                },
            )
            Screen.SET -> selected?.let { set -> SetPage(
                db.getSets().firstOrNull { it.id == set.id } ?: set, cards, phrases.size, ::goBack,
                { screen = Screen.CARDS }, { editor = null; cardDialog = true }, { importer = true }, { textImporter = true },
                { setNameEditor = true }, { deleteSetDialog = true }, { screen = Screen.WRITING }, { screen = Screen.PHRASES },
                { phraseImporter = true },
                {
                    cardExportSetId = set.id
                    exportCardsLauncher.launch(set.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".csv")
                },
                onPrograms = { screen=Screen.STUDY },
            ) }
            Screen.CARDS -> selected?.let { set -> CardsPage(cards, db.getScheduledCardsByIds(cards.map { it.id }).associateBy { it.cardId }, clock, set.isReadOnly || set.name == "Extra", { screen = Screen.SET },
                { card -> editor = card.copy(translation = db.getCardTranslation(card.id, AppLanguage.RUSSIAN.code) ?: card.translation); cardEditError = null; cardDialog = true }, { card -> db.deleteCard(set.id, card.id); cards = db.getBrowseCards(set.id, appLanguage.code); reloadSets() },
                { editor = null; cardDialog = true }, { card -> cardInfo = card }, db, globalBrowse = set.name == "Extra") }
            Screen.PHRASES -> selected?.let { set ->
                val wordPlanner = remember(set.id, phrases, screen) {
                    db.getPhraseUnlockPlanner(set.id, trainingSettings?.firstLearningHskLevel ?: 1)
                }
                PhrasesPage(
                setName = if (set.name == "Extra") tr("Общий", "General") else set.name,
                phrases = phrases,
                wordPlanner = wordPlanner,
                learnedPhraseIds = db.getLearnedPhraseIds(phrases.map { it.id }, trainingSettings?.phraseCorrectAnswersRequired ?: 3),
                readOnly = set.isReadOnly || set.name == "Extra",
                onBack = { screen = Screen.SET },
                onAdd = { phraseEditor = null; phraseDialog = true },
                onEdit = { phraseEditor = it; phraseDialog = true },
                onDelete = { phrase -> db.deletePhrase(phrase.id); phrases = db.getBrowsePhrases(set.id, appLanguage.code) },
                onInfo = { phrase -> phraseInfo = phrase },
                globalBrowse = set.name == "Extra",
            ) }
            Screen.WRITING -> WritingPracticePage(
                onBack = { screen = Screen.SET },
                allowedHanzi = cards.flatMap { card -> card.hanzi.map(Char::toString) }.toSet(),
            )
            Screen.TRAINING -> trainingSettings?.let { settings -> Training(
                trainingCards,
                if (voluntaryReview) db.getScheduledCardsByIds(trainingCards.map { it.id }) else localTrainingSet?.let { set -> if (localTrainingMode != LocalTrainingMode.WORDS) db.getPhraseTrainingScheduledCards(set.id) else db.getLocalScheduledTrainingCards(set.id) }
                    ?: db.getScheduledTrainingCards(settings.firstLearningHskLevel, learningUserSetId),
                settings.firstLearningHskLevel,
                learningUserSetId,
                localTrainingSet?.id,
                localTrainingSet?.name,
                localTrainingMode,
                settings.phraseTrainingUserTextsOnly,
                localTrainingPhrases,
                localPhraseKnownCards,
                SchedulerConfig(
                    workingStackSize = settings.workingStackSize,
                    studyShare = settings.studyShare,
                    correctAnswersPerCycle = settings.wordCorrectAnswersRequired,
                    reviewStartingCorrectAnswers = settings.reviewStartingCorrectAnswers,
                    initialIntervalMillis = settings.minReviewIntervalMillis,
                    minIntervalMillis = settings.minReviewIntervalMillis,
                ),
                settings.phraseCorrectAnswersRequired,
                settings.autoPronounce,
                appLanguage.code,
                db,
                clock,
                ::leaveSet,
                {
                    phraseTrainingCompletionMessage = "Все фразы словаря «${localTrainingSet?.name.orEmpty()}» выучены."
                    leaveSet()
                },
                matchWordsAfterPhrase = settings.matchWordsAfterPhrase,
                speechWarmupEnabled = settings.speechWarmupEnabled,
                wordExercisesAfterMatching = settings.wordExercisesAfterMatching,
                includeUserPhrasesInMainTraining = settings.includeUserPhrasesInMainTraining,
                hanziFontMode = settings.hanziFontMode,
                voluntaryReview = voluntaryReview,
            ) }
            Screen.RESULT -> result?.let { summary -> Result(summary,
                { trainingSettings?.let(::openTraining) },
                ::leaveSet,
                ::leaveSet) }
        }
    } }
    }
    if (newSet) SetDialog({ newSet = false }) { name, description ->
        val id = db.createSet(name, description); newSet = false; reloadSets(); db.getSets().first { it.id == id }.let(::openSet)
    }
    if (cardDialog) selected?.let { set -> CardDialog(
        card = editor,
        englishTranslation = editor?.let { db.getCardTranslation(it.id, AppLanguage.ENGLISH.code).orEmpty() }.orEmpty(),
        errorText = cardEditError,
        dismiss = { cardDialog = false; cardEditError = null },
    ) { h, p, t, en, n, partOfSpeech ->
        val systemEditor = editor?.takeIf { it.isSystem }
        if (systemEditor != null) {
            try {
                db.updateSystemCard(if (set.name == "Extra") db.getCardOwnerSetId(systemEditor.id) else set.id,
                    systemEditor.copy(hanzi = h, pinyin = p, translation = t, note = n, partOfSpeech = partOfSpeech), en)
                cards = db.getBrowseCards(set.id, appLanguage.code)
                reloadSets()
                cardDialog = false
                cardEditError = null
            } catch (error: IllegalArgumentException) {
                cardEditError = error.message
            }
        } else {
            val draft = CardDraft(h, p, t, en, n, partOfSpeech, editor?.id)
            val candidates = db.findCardsByHanzi(h).filter { it.id != editor?.id }
            if (candidates.isEmpty()) {
                val cardId = editor?.let {
                    db.updateCard(it.copy(hanzi = h, pinyin = p, translation = t, note = n, partOfSpeech = partOfSpeech)); it.id
                } ?: db.addCard(set.id, h, p, t, n, partOfSpeech)
                db.saveCardTranslation(cardId, AppLanguage.ENGLISH.code, en)
                cards = db.getBrowseCards(set.id, appLanguage.code); reloadSets(); cardDialog = false
            } else {
                pendingCardDraft = draft
                cardConflictCandidates = candidates
                cardDialog = false
            }
        }
    } }
    pendingCardDraft?.let { draft -> selected?.let { set -> CardConflictDialog(
        draft = draft,
        candidates = cardConflictCandidates,
        dismiss = { pendingCardDraft = null; cardConflictCandidates = emptyList() },
        useExisting = { existing ->
            if (draft.replacingCardId == null) db.linkExistingCard(set.id, existing.id)
            else db.replaceCardInSet(if(set.name=="Extra") db.getCardOwnerSetId(draft.replacingCardId) else set.id,
                draft.replacingCardId, existing.id)
            cards = db.getBrowseCards(set.id, appLanguage.code); reloadSets(); pendingCardDraft = null; cardConflictCandidates = emptyList()
        },
        createNew = {
            val cardId = if (draft.replacingCardId == null) {
                db.addCard(set.id, draft.hanzi, draft.pinyin, draft.translation, draft.note, draft.partOfSpeech)
            } else {
                db.updateCard(cards.first { it.id == draft.replacingCardId }.copy(hanzi = draft.hanzi, pinyin = draft.pinyin, translation = draft.translation, note = draft.note, partOfSpeech = draft.partOfSpeech))
                draft.replacingCardId
            }
            db.saveCardTranslation(cardId, AppLanguage.ENGLISH.code, draft.translationEnglish)
            cards = db.getBrowseCards(set.id, appLanguage.code); reloadSets(); pendingCardDraft = null; cardConflictCandidates = emptyList()
        },
    ) } }
    if (importer) selected?.let { set -> ImportDialog({ importer = false }) { rows, correctTranslation ->
        db.importCardListRows(set.id, rows, correctTranslation); cards = db.getBrowseCards(set.id, appLanguage.code); reloadSets(); importer = false
    } }
    cardTransferMessage?.let { message -> AlertDialog(
        onDismissRequest = { cardTransferMessage = null },
        title = { Text(tr("Экспорт карточек", "Export cards")) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { cardTransferMessage = null }) { Text("OK") } },
    ) }
    if (textImporter) selected?.let { set -> TextImportDialog(
        dismiss = { textImporter = false },
        importText = { text ->
            val result = analyzeChineseText(text, db.getTextImportCards())
            val importedPhraseCount = db.importRecognizedText(
                set.id,
                result.recognizedCards.map { it.id },
                result.recognisedPhrases,
            )
            cards = db.getBrowseCards(set.id, appLanguage.code)
            reloadSets()
            result.copy(importedPhraseCount = importedPhraseCount)
        },
    ) }
    if (phraseImporter) selected?.let { set -> PhraseImportDialog(
        setId = set.id, language = appLanguage, db = db,
        dismiss = { phraseImporter = false },
        onImported = {
            cards = db.getBrowseCards(set.id, appLanguage.code)
            phrases = db.getBrowsePhrases(set.id, appLanguage.code)
            reloadSets()
        },
    ) }
    if (setNameEditor) selected?.let { set -> SetNameDialog(set.name, { setNameEditor = false }) { name ->
        db.updateSetName(set.id, name)
        selected = db.getSets().first { it.id == set.id }
        reloadSets()
        setNameEditor = false
    } }
    if (phraseDialog) selected?.let { set -> PhraseDialog(
        phrase = phraseEditor,
        setId = phraseEditor?.setId ?: set.id,
        cards = cards,
        dismiss = { phraseDialog = false },
        save = { phrase, linkedCardIds ->
            db.savePhrase(phrase, linkedCardIds)
            phrases = db.getBrowsePhrases(set.id, appLanguage.code)
            phraseDialog = false
        },
    ) }
    if (deleteSetDialog) selected?.let { set -> AlertDialog(
        onDismissRequest = { deleteSetDialog = false },
        title = { Text("Удалить словарь?") },
        text = { Text(tr("Словарь «${set.name}» будет удалён. Пользовательские слова, которые не входят в другие словари, также будут удалены.", "The dictionary “${set.name}” will be deleted. User cards that are not used in other dictionaries will also be deleted.")) },
        confirmButton = { Button(onClick = { db.deleteSet(set.id); deleteSetDialog = false; leaveSet() }, modifier = Modifier.testTag("dialog.delete.confirm"), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = { deleteSetDialog = false }) { Text("Отмена") } },
    ) }
    cardInfo?.let { card -> CardInfoDialog(
        card = card,
        details = cardInfoRevision.let { db.getCardLearningDetails(card.id) },
        dictionaryNames = db.getCardSetNames(card.id),
        relatedPhrases = db.getRelatedPhrases(card.id, appLanguage.code),
        writingProgress = card.hanzi.map(Char::toString).associateWith { db.getWritingProgress(it) },
        correctAnswersRequired = trainingSettings?.wordCorrectAnswersRequired ?: 5,
        minimumReviewIntervalMillis = trainingSettings?.minReviewIntervalMillis ?: 24L * 60 * 60 * 1000,
        speechWarmupEnabled = trainingSettings?.speechWarmupEnabled ?: true,
        onScheduleReview = { multiplier ->
            val interval = (trainingSettings?.minReviewIntervalMillis ?: 24L * 60 * 60 * 1000) * multiplier
            val scheduled = CardScheduler().scheduleManualReview(
                db.getCardLearningDetails(card.id).schedule,
                interval,
                clock.nowMillis(),
            )
            db.saveScheduledCards(listOf(scheduled))
            cardInfoRevision++
            reloadSets()
        },
        dismiss = { cardInfo = null },
    ) }
    phraseInfo?.let { phrase -> PhraseInfoDialog(
        phrase = phrase,
        details = db.getPhraseLearningDetails(phrase.id),
        wordPlanner = remember(phrase, cardInfoRevision) { db.getPhraseUnlockPlanner(phrase.setId, trainingSettings?.firstLearningHskLevel ?: 1) },
        correctAnswersRequired = trainingSettings?.phraseCorrectAnswersRequired ?: 3,
        speechWarmupEnabled = trainingSettings?.speechWarmupEnabled ?: true,
        dismiss = { phraseInfo = null },
    ) }
    if (detailedStatsOpen) DetailedStatisticsDialog(
        stats = db.getDetailedLearningStats(appLanguage.code),
        dismiss = { detailedStatsOpen = false },
    )
    phraseTrainingCompletionMessage?.let { message -> AlertDialog(
        onDismissRequest = { phraseTrainingCompletionMessage = null },
        title = { Text("Фразы выучены") },
        text = { Text(message) },
        confirmButton = { Button(onClick = { phraseTrainingCompletionMessage = null }) { Text("Хорошо") } },
    ) }
}

@Composable
private fun Home(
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
private fun TrainingModePage(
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
    var includeUserPhrasesInMainTraining by remember(savedSettings) { mutableStateOf(savedSettings?.includeUserPhrasesInMainTraining ?: false) }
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
    var dailyGoal by remember(savedSettings) { mutableIntStateOf((savedSettings?.dailyCorrectGoal ?: 200).coerceIn(0,9999)) }
    var showAiTemplates by remember { mutableStateOf(false) }
    var confirmProgressImport by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val hasProgress = savedSettings != null
    val editable = !resetRequested
    var audioAvailable by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            val languageStatus = if (status == TextToSpeech.SUCCESS) engine?.setLanguage(Locale.SIMPLIFIED_CHINESE) else TextToSpeech.ERROR
            audioAvailable = status == TextToSpeech.SUCCESS && languageStatus != TextToSpeech.LANG_MISSING_DATA && languageStatus != TextToSpeech.LANG_NOT_SUPPORTED && languageStatus != TextToSpeech.ERROR
        }
        onDispose { engine?.shutdown() }
    }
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
        Text(tr("Норма правильных ответов за день: $dailyGoal", "Daily correct-answer goal: $dailyGoal"),fontWeight=FontWeight.Medium)
        Slider(value=dailyGoal.toFloat(),onValueChange={ dailyGoal=it.roundToInt().coerceIn(0,9999) },
            valueRange=0f..9999f,enabled=editable,modifier=Modifier.testTag("mode.dailyGoal"))
        Text(tr("От 0 до 9999. Значение 0 отключает норму; счётчик ответов сохраняется.",
            "0–9999. Zero disables the goal; answers are still counted."),style=MaterialTheme.typography.bodySmall)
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
                Text(tr("При тренировке фраз использовать только пользовательские тексты", "Use only user texts in phrase training"), fontWeight = FontWeight.Medium)
                Text(tr("Системные фразы не попадут в режим «Фразы» словаря.", "Bundled phrases will be excluded from a dictionary's Phrases mode."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = phraseTrainingUserTextsOnly, onCheckedChange = { phraseTrainingUserTextsOnly = it }, enabled = editable)
        }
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
        progressTransferMessage?.let { message ->
            Text(
                message,
                color = if (message.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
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
                        dailyGoal,
                        includeUserPhrasesInMainTraining,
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
            TextButton(onClick = { aiTemplates = ru.kuzmin.hanzi.training.AiPromptTemplates() }, enabled = editable) {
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
private fun DetailedStatisticsDialog(stats: DetailedLearningStats, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Подробная статистика", "Detailed statistics")) },
        text = {
            Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PeriodStatisticsSection(tr("Сегодня", "Today"), stats.today)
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
private fun ActivityBars(values: List<Int>) {
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        values.forEach { value ->
            Box(Modifier.weight(1f).height((6 + value * 32 / max).dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)))
        }
    }
}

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

@Composable
private fun SetPage(
    set: CardSet,
    cards: List<HanziCard>,
    phraseCount: Int,
    onBack: () -> Unit,
    onCards: () -> Unit,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    onImportText: () -> Unit,
    onEditName: () -> Unit,
    onDelete: () -> Unit,
    onWriting: () -> Unit,
    onPhrases: () -> Unit,
    onImportPhrases: () -> Unit,
    onExportCards: () -> Unit,
    onPrograms: () -> Unit = {},
) {
    val learnedPercent = if (set.cardCount == 0) 0 else set.waitingCards * 100 / set.cardCount
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BackButton(onBack)
        if (set.name == "Extra") {
            Text(tr("Общий", "General"), style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = onCards, modifier = Modifier.fillMaxWidth().testTag("set.cards")) { Text("Карточки (${cards.size})") }
            OutlinedButton(onClick = onPhrases, modifier = Modifier.fillMaxWidth().testTag("set.phrases")) { Text("Фразы ($phraseCount)") }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(set.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!set.isReadOnly) TextButton(onClick = onEditName, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Изменить") }
        }
        if (set.description.isNotBlank()) Text(set.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SetStatRow("Всего слов", set.cardCount.toString(), "Все карточки в словаре")
            SetStatRow("В очереди и обучении", set.trainingCards.toString(), "Карточки, доступные для текущего обучения")
            SetStatRow("Выучено", set.learnedCards.toString(), "На повторении или освоено")
            SetStatRow("На повторении", set.waitingCards.toString(), "Таймер повторения взведён")
            SetStatRow("Выучено", "$learnedPercent%", "Доля карточек с активным таймером")
        } }
        OutlinedButton(onClick = onCards, modifier = Modifier.fillMaxWidth().testTag("set.cards")) { Text(tr("Карточки (${cards.size})", "Cards (${cards.size})")) }
        OutlinedButton(onClick = onPhrases, modifier = Modifier.fillMaxWidth().testTag("set.phrases")) { Text(tr("Фразы ($phraseCount)", "Phrases ($phraseCount)")) }
        OutlinedButton(onClick=onPrograms,modifier=Modifier.fillMaxWidth().testTag("set.programs")) { Text("Тренировки") }
        if (set.name.matches(Regex("HSK-[1-6]"))) {
            OutlinedButton(onClick = onWriting, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Письмо и черты", "Writing and strokes"))
            }
        }
        if (!set.isReadOnly) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onAdd, modifier = Modifier.weight(1f).testTag("set.addCard")) { Text("+ Карточка") }
                OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f).testTag("set.importList")) { Text("Импорт списка") }
            }
            OutlinedButton(onClick = onImportText, modifier = Modifier.fillMaxWidth().testTag("set.importText")) { Text("Импорт текста") }
            OutlinedButton(onClick = onImportPhrases, modifier = Modifier.fillMaxWidth().testTag("set.importPhrases")) { Text(tr("Импорт фраз", "Import phrases")) }
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth().testTag("set.delete"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Удалить словарь") }
        }
        OutlinedButton(onClick = onExportCards, enabled = cards.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("set.exportCards")) { Text(tr("Экспорт карточек (CSV)", "Export cards (CSV)")) }
        if (cards.isEmpty()) Text("Добавьте карточку вручную или вставьте список.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun CardSet.isSystemSet() = name.matches(Regex("HSK-[1-6]")) || name == "Extra"

@Composable private fun SetStatRow(label: String, value: String, explanation: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(label, fontWeight = FontWeight.Medium)
        Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable private fun Stat(label: String, value: String, modifier: Modifier) = Column(modifier) {
    Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardsPage(cards: List<HanziCard>, schedules: Map<Long, ru.kuzmin.hanzi.training.ScheduledCard>, clock: ru.kuzmin.hanzi.training.TrainingClock, readOnly: Boolean, onBack: () -> Unit, onEdit: (HanziCard) -> Unit, onDelete: (HanziCard) -> Unit, onAdd: () -> Unit, onInfo: (HanziCard) -> Unit, db: HanziDatabase, globalBrowse: Boolean = false) {
    var query by remember { mutableStateOf("") }
    var now by remember(clock) { mutableLongStateOf(clock.nowMillis()) }
    var filter by remember { mutableStateOf(ru.kuzmin.hanzi.training.CardListFilter()) }
    var showFilter by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val phraseCounts by produceState<Map<Long, Int>?>(null, db, cards) {
        value = withContext(Dispatchers.IO) { db.getLinkedPhraseCounts(cards.map { it.id }) }
    }
    val ordered = remember(cards, schedules, now) {
        val byId = cards.associateBy { it.id }
        ru.kuzmin.hanzi.training.cardBrowseOrder(cards.map { it.id }, schedules, now).mapNotNull(byId::get)
    }
    val shown = remember(ordered, query, filter, schedules, now, phraseCounts) {
        ordered.filter { card ->
            filter.matchesText(card, query) &&
                (phraseCounts != null || filter.minPhrases == null && filter.maxPhrases == null) &&
                filter.accepts(schedules[card.id], now, phraseCounts?.get(card.id) ?: 0)
        }
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        BackButton(onBack)
        Text("Карточки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (!readOnly) TextButton(onClick = onAdd, modifier = Modifier.testTag("cards.add")) { Text("Добавить") }
            TextButton(onClick = { now = clock.nowMillis(); showFilter = true }, modifier = Modifier.testTag("cards.filter")) {
                Text(if (filter == ru.kuzmin.hanzi.training.CardListFilter()) "Фильтр" else "Фильтр •")
            }
            TextButton(onClick = {
                val ids = shown.map { it.id }
                scope.launch {
                    val csv = withContext(Dispatchers.IO) { db.exportCardListCsv(ids) }
                    clipboard.setText(AnnotatedString(csv))
                    android.widget.Toast.makeText(context, "Скопировано карточек: ${ids.size}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }, enabled = shown.isNotEmpty(), modifier = Modifier.testTag("cards.copy")) { Text("Скопировать") }
        }
        OutlinedTextField(query, { query = it }, label = { Text("Поиск") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("cards.search")); Spacer(Modifier.height(10.dp))
        if (cards.any { it.isSystem }) Text(tr("Чтобы исправить встроенную карточку, нажмите и удерживайте её.", "To correct a built-in card, press and hold it."), style = MaterialTheme.typography.bodySmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(shown, key = { it.id }) { card ->
            val schedule = schedules[card.id]
            val statusColor = when {
                schedule?.status == CardStatus.REVIEW_WAITING && schedule.nextReviewAt > now -> Color(0xFF25986D)
                schedule?.status == CardStatus.MASTERED -> Color(0xFF25986D)
                schedule?.status == CardStatus.LEARNING || (schedule?.status == CardStatus.REVIEW_WAITING && schedule.nextReviewAt <= now) -> Color(0xFFE8AD2C)
                else -> MaterialTheme.colorScheme.surface
            }
            val editModifier = when {
                card.isSystem -> Modifier.combinedClickable(
                    onClick = {}, onLongClick = { onEdit(card) },
                    onLongClickLabel = tr("Исправить карточку", "Correct card"),
                )
                (!readOnly || globalBrowse) && !card.isSystem -> Modifier.clickable { onEdit(card) }
                else -> Modifier
            }
            Card(Modifier.fillMaxWidth().testTag("cards.card.${card.id}").then(editModifier), colors = CardDefaults.cardColors(containerColor = statusColor)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(displayHanzi(card.hanzi), fontSize = 30.sp, textAlign = TextAlign.Center, modifier = Modifier.width(74.dp)); Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(card.pinyin, fontWeight = FontWeight.Medium)
                        if (card.isSystem && !readOnly) Text("  ◆", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                    Text(card.translation, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (card.partOfSpeech.isNotBlank()) Text(card.partOfSpeech, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.widthIn(min = 48.dp, max = 76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = { onInfo(card) }) { Text("ⓘ") }
                    if (schedule != null && schedule.status == CardStatus.REVIEW_WAITING && schedule.nextReviewAt > now) {
                        val timer = tr(ru.kuzmin.hanzi.training.cardReviewTimer(schedule.nextReviewAt - now),
                                ru.kuzmin.hanzi.training.cardReviewTimer(schedule.nextReviewAt - now, english = true))
                        Text(timer, fontSize = 11.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("cards.timer.${card.id}"))
                    }
                }
                if (!readOnly) TextButton(onClick = { onDelete(card) }) { Text("Удалить") }
            }
        } } }
    }
    if (showFilter) CardListFilterDialog(filter, query, { showFilter = false }) { selectedFilter, selectedQuery ->
        filter = selectedFilter; query = selectedQuery; now = clock.nowMillis(); showFilter = false
    }
}

@Composable
private fun CardInfoDialog(
    card: HanziCard,
    details: CardLearningDetails,
    dictionaryNames: List<String> = emptyList(),
    relatedPhrases: List<RelatedPhraseInfo> = emptyList(),
    writingProgress: Map<String, WritingProgress> = emptyMap(),
    stackPosition: Int? = null,
    safeForExercise: Boolean = false,
    correctAnswersRequired: Int = 5,
    minimumReviewIntervalMillis: Long = 0,
    onScheduleReview: ((Long) -> Unit)? = null,
    speechWarmupEnabled: Boolean = true,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    var speechUnavailable by remember { mutableStateOf(false) }
    var showSpeechHelp by remember { mutableStateOf(false) }
    var reviewMenuOpen by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            val languageStatus = if (status == TextToSpeech.SUCCESS) engine?.setLanguage(Locale.SIMPLIFIED_CHINESE) else TextToSpeech.ERROR
            if (status == TextToSpeech.SUCCESS && languageStatus != null && languageStatus != TextToSpeech.LANG_MISSING_DATA && languageStatus != TextToSpeech.LANG_NOT_SUPPORTED && languageStatus != TextToSpeech.ERROR) {
                speech = engine
            } else {
                speechUnavailable = true
            }
        }
        onDispose { engine?.stop(); engine?.shutdown() }
    }
    fun pronounce(text: String) {
        val engine = speech
        if (engine == null || speechUnavailable) showSpeechHelp = true
        else if (!speakChinese(engine, text, speechWarmupEnabled, "card-info-${System.nanoTime()}")) showSpeechHelp = true
    }
    val schedule = details.schedule
    val queueStatus = when (schedule.status) {
        CardStatus.NEW -> tr("Ещё не взята в ротацию", "Not yet in rotation")
        CardStatus.LEARNING -> tr("В процессе изучения", "Learning now")
        CardStatus.REVIEW_WAITING -> if (details.reviewDueInMillis > 0) {
            tr("В очереди на повторение; таймер: ${formatReviewInterval(details.reviewDueInMillis)}", "Waiting for review; timer: ${formatReviewIntervalEnglish(details.reviewDueInMillis)}")
        } else tr("В очереди на повторение; срок уже наступил", "Review is due")
        CardStatus.MASTERED -> tr("Выучена", "Learned")
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (safeForExercise) tr("Состояние карточки", "Card status") else tr("Карточка", "Card")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!safeForExercise) {
                    Text(displayHanzi(card.hanzi), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(card.pinyin, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { pronounce(card.hanzi) }) { Text("🔊") }
                    }
                    Text(card.translation, style = MaterialTheme.typography.bodyLarge)
                    if (card.partOfSpeech.isNotBlank()) Text(card.partOfSpeech, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (card.note.isNotBlank()) Text(card.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val characters = remember(card.hanzi) { loadWritingCharacters(context).filter { it.hanzi in card.hanzi.map(Char::toString).toSet() } }
                    if (characters.isNotEmpty()) {
                        var selectedCharacter by remember(card.id) { mutableIntStateOf(0) }
                        val shown = characters[selectedCharacter.coerceIn(0, characters.lastIndex)]
                        Text(tr("Черты", "Strokes"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        if (characters.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            characters.forEachIndexed { index, character -> TextButton(onClick = { selectedCharacter = index }) { Text(character.hanzi) } }
                        }
                        WritingCharacterPreview(shown, Modifier.fillMaxWidth().height(170.dp))
                        writingProgress[shown.hanzi]?.let { progress ->
                            Text(tr("Сейчас нужно дописать ${progress.requiredTailStrokes} черт(ы)", "Currently requires ${progress.requiredTailStrokes} trailing stroke(s)"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider()
                }
                Text(tr("Статус обучения", "Learning status"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(queueStatus, fontWeight = FontWeight.Medium)
                if (stackPosition != null) Text(tr("В текущем стеке: позиция $stackPosition", "In current stack: position $stackPosition"))
                else if (safeForExercise) Text(tr("Сейчас не в рабочем стеке", "Not in the current working stack"))
                if (dictionaryNames.isNotEmpty()) {
                    Text(tr("Словари", "Dictionaries"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Text(dictionaryNames.joinToString(", "))
                }
                Text(tr("Подочередь: ${schedule.repeatLevel}", "Queue level: ${schedule.repeatLevel}"))
                Text(tr("Верных ответов: ${schedule.totalCorrect}; ошибок: ${schedule.totalErrors}", "Correct: ${schedule.totalCorrect}; errors: ${schedule.totalErrors}"))
                Text(tr("Верно подряд в цикле: ${schedule.cycleCorrect} из $correctAnswersRequired", "Current streak: ${schedule.cycleCorrect} of $correctAnswersRequired"))
                Text(tr("Успешных циклов: ${schedule.successfulReviewCycles}", "Successful cycles: ${schedule.successfulReviewCycles}"))
                if (!safeForExercise && onScheduleReview != null && minimumReviewIntervalMillis > 0) {
                    Box {
                        OutlinedButton(onClick = { reviewMenuOpen = true }) {
                            Text(tr("Выучено: назначить повторение", "Learned: schedule review"))
                        }
                        DropdownMenu(expanded = reviewMenuOpen, onDismissRequest = { reviewMenuOpen = false }) {
                            listOf(1L, 2L, 4L, 8L, 16L, 32L).forEach { multiplier ->
                                DropdownMenuItem(
                                    text = {
                                        val interval = minimumReviewIntervalMillis * multiplier
                                        Text(tr("${multiplier}× · ${formatReviewInterval(interval)}", "${multiplier}× · ${formatReviewIntervalEnglish(interval)}"))
                                    },
                                    onClick = {
                                        reviewMenuOpen = false
                                        onScheduleReview(multiplier)
                                    },
                                )
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text(tr("Упражнения", "Exercises"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (details.exerciseStats.isEmpty()) {
                    Text(tr("Ответов пока нет", "No answers yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else details.exerciseStats.forEach { stat ->
                    val title = ExerciseType.entries.firstOrNull { it.name == stat.exerciseType }?.title
                        ?: when {
                            stat.exerciseType == "CHOICE_CONFUSION" -> tr("Перепутанное слово", "Confused word")
                            stat.exerciseType.isBlank() -> tr("Ранее записанные ответы", "Previously recorded answers")
                            else -> stat.exerciseType
                        }
                    Text("$title: ${stat.correct + stat.errors} (${tr("верно", "correct")} ${stat.correct}, ${tr("ошибок", "errors")} ${stat.errors})")
                }
                val writing = details.exerciseStats.firstOrNull { it.exerciseType == ExerciseType.WRITE_HANZI.name }
                if (writing != null) Text(tr("Письмо: ${writing.correct} верно, ${writing.errors} ошибок", "Writing: ${writing.correct} correct, ${writing.errors} errors"))
                if (!safeForExercise) {
                    HorizontalDivider()
                    Text(tr("Связанные фразы", "Related phrases"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    if (relatedPhrases.isEmpty()) Text(tr("Связанных фраз пока нет", "No related phrases yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    relatedPhrases.forEach { info ->
                        val phrase = info.phrase
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(phrase.content, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                    TextButton(onClick = { pronounce(phrase.content) }) { Text("🔊") }
                                }
                                if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin)
                                if (phrase.translation.isNotBlank()) Text(phrase.translation, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(tr("Показов: ${info.presentationCount}; верно: ${info.correct}; ошибок: ${info.errors}", "Shown: ${info.presentationCount}; correct: ${info.correct}; errors: ${info.errors}"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(tr("Закрыть", "Close")) } },
    )
    if (showSpeechHelp) AlertDialog(
        onDismissRequest = { showSpeechHelp = false },
        title = { Text(tr("Китайский голос недоступен", "Chinese voice is unavailable")) },
        text = { Text(tr("Озвучивание не включено. В Android откройте: Настройки → Система → Язык и ввод → Синтез речи, затем установите или выберите голос «китайский (упрощённый)».", "Audio remains off. In Android open Settings → System → Languages & input → Text-to-speech output, then install or select a Chinese (Simplified) voice.")) },
        confirmButton = { TextButton(onClick = { showSpeechHelp = false }) { Text(tr("Понятно", "OK")) } },
    )
}

@Composable
private fun PhraseWords(phrase: DictionaryPhrase, planner: PhraseUnlockPlanner) {
    val status = remember(phrase, planner) { planner.inspect(phrase) }
    if (status.words.isEmpty()) return
    val normal = MaterialTheme.colorScheme.onSurfaceVariant
    val red = MaterialTheme.colorScheme.error
    val text = buildAnnotatedString {
        append(tr("Слова: ", "Words: "))
        status.words.forEachIndexed { index, word ->
            if (index > 0) append(", ")
            val start = length
            append(word.word)
            addStyle(SpanStyle(color = when (word.state) {
                PhraseWordState.LEARNED -> Color(0xFF25804F)
                PhraseWordState.INTRODUCED -> normal
                PhraseWordState.BLOCKING -> red
            }), start, length)
        }
    }
    BasicText(text, modifier = Modifier.fillMaxWidth().testTag("phrase.words.${phrase.id}"),
        style = MaterialTheme.typography.bodySmall.copy(color = normal))
    if (status.unavailableWords.isNotEmpty()) Text(
        tr("Нет доступной новой карточки в этом словаре: ${status.unavailableWords.joinToString(", ")}",
            "No available new card in this dictionary: ${status.unavailableWords.joinToString(", ")}"),
        modifier = Modifier.testTag("phrase.unavailable.${phrase.id}"),
        style = MaterialTheme.typography.bodySmall, color = red,
    )
}

@Composable
private fun PhrasesPage(
    setName: String,
    phrases: List<DictionaryPhrase>,
    wordPlanner: PhraseUnlockPlanner,
    learnedPhraseIds: Set<Long>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (DictionaryPhrase) -> Unit,
    onDelete: (DictionaryPhrase) -> Unit,
    onInfo: (DictionaryPhrase) -> Unit,
    globalBrowse: Boolean = false,
) {
    var query by remember { mutableStateOf("") }
    val shown = phrases.filter { phrase ->
        listOf(phrase.content, phrase.pinyin, phrase.translation, phrase.textKey, phrase.construction, phrase.linkedHanzi.joinToString()).any { it.contains(query, true) }
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        BackButton(onBack)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Фразы", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(tr("Словарь: $setName", "Dictionary: $setName"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!readOnly) TextButton(onClick = onAdd) { Text("+ Добавить") }
        }
        OutlinedTextField(query, { query = it }, label = { Text(tr("Поиск", "Search")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Text(tr("Зелёный — выучено; обычный — в обучении; красный — блокирует фразу.", "Green: learned; normal: introduced; red: blocks the phrase."), style = MaterialTheme.typography.bodySmall)
        if (shown.isEmpty()) {
            Text(
                if (phrases.isEmpty()) tr("Пока нет фраз. Добавьте предложение, диалог или небольшой текст и свяжите его с карточками словаря.", "There are no phrases yet. Add a sentence, dialogue, or short text and link it to dictionary cards.") else tr("Ничего не найдено.", "Nothing found."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.id }) { phrase ->
                    Card(Modifier.fillMaxWidth().then(if (readOnly && !globalBrowse) Modifier else Modifier.clickable { onEdit(phrase) })) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${phrase.textKey} · ${phrase.number}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(phrase.content, style = MaterialTheme.typography.titleMedium)
                            if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (phrase.translation.isNotBlank()) Text(phrase.translation)
                            if (phrase.id in learnedPhraseIds) Text(tr("Выучена", "Learned"), color = Color(0xFF25986D), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                            PhraseWords(phrase, wordPlanner)
                            if (phrase.construction.isNotBlank()) Text(tr("Конструкция: ${phrase.construction}", "Pattern: ${phrase.construction}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                TextButton(onClick = { onInfo(phrase) }, contentPadding = PaddingValues(0.dp)) { Text(tr("Свойства и статистика", "Details and statistics")) }
                                if (!readOnly) TextButton(onClick = { onDelete(phrase) }, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Удалить") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhraseInfoDialog(
    phrase: DictionaryPhrase,
    details: PhraseLearningDetails,
    wordPlanner: PhraseUnlockPlanner,
    correctAnswersRequired: Int = 3,
    speechWarmupEnabled: Boolean = true,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.setLanguage(Locale.SIMPLIFIED_CHINESE)?.let { result ->
                    if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED && result != TextToSpeech.ERROR) speech = engine
                }
            }
        }
        onDispose { engine?.stop(); engine?.shutdown() }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Фраза", "Phrase")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(phrase.content, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { speech?.let { speakChinese(it, phrase.content, speechWarmupEnabled, "phrase-info-${System.nanoTime()}") } }, enabled = speech != null) { Text("🔊") }
                }
                if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, style = MaterialTheme.typography.titleMedium)
                if (phrase.translation.isNotBlank()) Text(phrase.translation)
                Text(tr("Текст: ${phrase.textKey} · ${phrase.number}", "Text: ${phrase.textKey} · ${phrase.number}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (phrase.construction.isNotBlank()) Text(tr("Конструкция: ${phrase.construction}", "Pattern: ${phrase.construction}"), style = MaterialTheme.typography.bodySmall)
                PhraseWords(phrase, wordPlanner)
                Text(tr("Зелёный — выучено; обычный — в обучении; красный — блокирует фразу.", "Green: learned; normal: introduced; red: blocks the phrase."), style = MaterialTheme.typography.bodySmall)
                if (phrase.exerciseTypes.isNotEmpty()) Text(tr("Упражнения: ${phrase.exerciseTypes.joinToString { it.title }}", "Exercises: ${phrase.exerciseTypes.joinToString { it.title }}"), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(tr("Статистика", "Statistics"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                val accuracy = if (details.correct + details.errors == 0) null else details.correct * 100 / (details.correct + details.errors)
                Text(tr("Показов: ${details.presentationCount}; верно: ${details.correct}; ошибок: ${details.errors}", "Shown: ${details.presentationCount}; correct: ${details.correct}; errors: ${details.errors}") + (accuracy?.let { "; ${tr("точность", "accuracy")} $it%" } ?: ""))
                Text(tr("Верно подряд во всех упражнениях: ${details.correctStreak}", "Streak across all exercises: ${details.correctStreak}"))
                Text(tr("Верно подряд в «Сборке предложения»: ${details.sentenceOrderStreak}", "Sentence-order streak: ${details.sentenceOrderStreak}"))
                if (details.cardProgress.isNotEmpty()) {
                    Text(tr("Прогресс по словам", "Progress by word"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    details.cardProgress.forEach { item ->
                        Text("${item.hanzi}: ${tr("подряд", "streak")} ${item.correctStreak}/$correctAnswersRequired; ${tr("попыток", "attempts")} ${item.exerciseCount}" + (item.retryExerciseType?.let { "; ${tr("повторить", "retry")} ${it.title}" } ?: ""))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(tr("Закрыть", "Close")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Training(
    initialCards: List<HanziCard>,
    scheduledCards: List<ru.kuzmin.hanzi.training.ScheduledCard>,
    firstHskLevel: Int,
    learningUserSetId: Long?,
    localTrainingSetId: Long?,
    localTrainingSetName: String?,
    localTrainingMode: LocalTrainingMode,
    phraseTrainingUserTextsOnly: Boolean,
    localTrainingPhrases: List<DictionaryPhrase>,
    localPhraseKnownCards: PhraseVocabulary,
    schedulerConfig: SchedulerConfig,
    phraseCorrectAnswersRequired: Int,
    autoPronounce: Boolean,
    languageCode: String,
    db: HanziDatabase,
    clock: ru.kuzmin.hanzi.training.TrainingClock,
    onBack: () -> Unit,
    onPhraseTrainingCompleted: () -> Unit,
    matchWordsAfterPhrase: Boolean = true,
    speechWarmupEnabled: Boolean = true,
    wordExercisesAfterMatching: Boolean = true,
    wordDrillIds: List<Long>? = null,
    onWordDrillProgress: (List<Long>) -> Unit = {},
    hanziFontMode: HanziFontMode = HanziFontMode.MIXED,
    voluntaryReview: Boolean = false,
    queueContext: (() -> ru.kuzmin.hanzi.training.TrainingQueueContext)? = null,
    wordDrillTotal: Int = wordDrillIds?.size ?: 0,
    includeUserPhrasesInMainTraining: Boolean = false,
) {
    remember(db,localTrainingSetId,firstHskLevel,phraseTrainingUserTextsOnly,includeUserPhrasesInMainTraining) {
        if(wordDrillIds == null) db.configureConsolidation(localTrainingSetId,firstHskLevel,phraseTrainingUserTextsOnly,
            includeUserPhrasesInMainTraining)
        true
    }
    var cards by remember(initialCards) { mutableStateOf(initialCards) }
    fun loadQueueCards(requiredIds: Collection<Long>, knownCards: List<HanziCard> = cards): List<HanziCard> {
        val knownIds = knownCards.mapTo(mutableSetOf()) { it.id }
        val missingIds = requiredIds.filter { it !in knownIds }.distinct()
        if (missingIds.isEmpty()) return knownCards
        val loaded = db.getCardsByIds(missingIds, languageCode)
        check(loaded.mapTo(mutableSetOf()) { it.id }.containsAll(missingIds)) {
            "Training queue contains missing cards: ${missingIds - loaded.map { it.id }.toSet()}"
        }
        return knownCards + loaded
    }
    var states by remember(scheduledCards) { mutableStateOf(scheduledCards.associateBy { it.cardId }) }
    var type by remember { mutableStateOf(ExerciseType.HANZI_TO_TRANSLATION) }
    var matchingBoard by remember { mutableStateOf<WordMatchingBoard?>(null) }
    var phraseMatchingQueue by remember { mutableStateOf<PhraseMatchingQueue?>(null) }
    var phraseMatchingCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var deferredLocalCompletion by remember { mutableStateOf<Map<Long, ScheduledCard>?>(null) }
    var activeIds by remember { mutableStateOf(emptyList<Long>()) }
    fun persistSession(session: TrainingSession) = db.saveTrainingSession(
        session.copy(activeCardIds=session.activeCardIds ?: activeIds))
    var round by remember { mutableStateOf(emptyList<Long>()) }
    var correctStreak by remember { mutableIntStateOf(0) }
    var attemptRevision by remember { mutableIntStateOf(0) }
    var deferredFailedExercises by remember { mutableStateOf(emptyMap<Long, ExerciseType>()) }
    var sentenceRetryPhraseId by remember { mutableStateOf<Long?>(null) }
    var phraseQueue by remember(localTrainingSetId, localTrainingMode) { mutableStateOf(emptyList<PhraseQueueEntry>()) }
    var initialized by remember { mutableStateOf(false) }
    var isAdvancing by remember { mutableStateOf(false) }
    var advanceError by remember { mutableStateOf<String?>(null) }
    var showTrainingInfo by remember { mutableStateOf(false) }
    var showCardManagement by remember { mutableStateOf(false) }
    var queuePreviewContext by remember { mutableStateOf<ru.kuzmin.hanzi.training.TrainingQueueContext?>(null) }
    var editingTrainingCard by remember { mutableStateOf<HanziCard?>(null) }
    var editingTrainingPhrase by remember { mutableStateOf<DictionaryPhrase?>(null) }
    var trainingEditError by remember { mutableStateOf<String?>(null) }
    var contentRevision by remember { mutableIntStateOf(0) }
    var trainingImportSetId by remember { mutableStateOf<Long?>(null) }
    val aiTemplates = remember(db) { db.getAiPromptTemplates() }
    var sessionTrainingPhrases by remember(localTrainingPhrases) { mutableStateOf(localTrainingPhrases) }
    var showLocalWordsCompleted by remember { mutableStateOf(false) }
    val scheduler = remember(schedulerConfig) { CardScheduler(schedulerConfig) }
    val localSetCardIds = remember(localTrainingSetId) {
        localTrainingSetId?.let(db::getSetCardIds).orEmpty()
    }
    val isWordDrill = wordDrillIds != null
    val isLocalTraining = localTrainingSetId != null || isWordDrill || voluntaryReview
    val isPhraseTraining = localTrainingMode != LocalTrainingMode.WORDS && localTrainingSetId != null
    var sessionPhraseVocabulary by remember(localPhraseKnownCards) { mutableStateOf(localPhraseKnownCards) }
    val wordVocabularyCache=remember(db,localTrainingSetId) { ru.kuzmin.hanzi.training.TrainingVocabularyCache() }
    fun wordVocabulary(active: Collection<Long>,source: Map<Long,ScheduledCard> = states): PhraseVocabulary =
        wordVocabularyCache.get(firstHskLevel,languageCode,contentRevision,source.values,active) {
            db.getKnownPhraseCards(firstHskLevel,active.toSet(),languageCode).map { it.hanzi }
        }
    fun refillAfterAnswer(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>): Map<Long, ScheduledCard> {
        // The parent owns the context and replenishes after an embedded word drill.
        if (isWordDrill) return after
        return after + db.replenishLearningStackAfterAnswer(before, after, schedulerConfig,
            firstHskLevel, learningUserSetId, localTrainingSetId, clock.nowMillis(),activeIds.toSet()).associateBy { it.cardId }
    }
    fun preparePhraseAvailability(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>): PhraseAvailabilityRefresh? {
        if (!isPhraseTraining || !ru.kuzmin.hanzi.training.newlyLearnedCards(before, after, clock.nowMillis())) return null
        val knownWords = db.getKnownPhraseCards(firstHskLevel, emptySet(), languageCode).map { it.hanzi }
        val vocabulary = if (knownWords.toSet() == sessionPhraseVocabulary.distractorWords.toSet()) sessionPhraseVocabulary else PhraseVocabulary(knownWords)
        var refreshedCards = cards
        var refreshedQueue = phraseQueue
        if (localTrainingMode == LocalTrainingMode.NEW_PHRASES) {
            refreshedCards = loadQueueCards(db.getPhraseTrainingCards(checkNotNull(localTrainingSetId), languageCode,
                phraseTrainingUserTextsOnly).map { it.id })
            val available = availablePhraseEntries(sessionTrainingPhrases, vocabulary, refreshedCards)
            val learned = db.getLearnedPhraseIds((phraseQueue + available).map { it.phraseId })
            refreshedQueue = ru.kuzmin.hanzi.training.refreshNewPhraseQueue(phraseQueue, available, learned,
                sentenceRetryPhraseId) { it.phraseId }
        }
        return PhraseAvailabilityRefresh(vocabulary, refreshedCards, refreshedQueue)
    }
    fun applyPhraseAvailability(refresh: PhraseAvailabilityRefresh?) {
        if (refresh == null) return
        sessionPhraseVocabulary = refresh.vocabulary
        cards = refresh.cards
        phraseQueue = refresh.queue
    }
    fun refreshPhraseAvailability(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>) {
        applyPhraseAvailability(preparePhraseAvailability(before, after))
    }
    fun checkLocalWordsCompleted(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>) {
        if (isLocalTraining && !isWordDrill && !isPhraseTraining &&
            localWordsCompletedAfterAnswer(localSetCardIds, before, after, clock.nowMillis())) {
            if (phraseMatchingQueue != null) deferredLocalCompletion = before else showLocalWordsCompleted = true
        }
    }
    val phraseTrainingCardIds = remember(cards, isPhraseTraining) { cards.mapTo(mutableSetOf()) { it.id } }
    val initialPhraseQueue = remember(isPhraseTraining, sessionTrainingPhrases, sessionPhraseVocabulary, cards) {
        if (!isPhraseTraining) emptyList() else availablePhraseEntries(sessionTrainingPhrases, sessionPhraseVocabulary, cards)
    }
    val headerVocabulary=sessionPhraseVocabulary
    val headerPhraseWordIds by produceState<Map<Long,List<Long>>?>(null,db,localTrainingSetId,isPhraseTraining,
        phraseTrainingUserTextsOnly,headerVocabulary,contentRevision) {
        value=if(!isPhraseTraining) emptyMap() else withContext(Dispatchers.IO) {
            val set=checkNotNull(localTrainingSetId)
            // New phrases filters its training queue; the header describes ALL available phrases.
            val all=uniquePhrasesByContent(db.getPhraseTrainingPhrases(set,languageCode,phraseTrainingUserTextsOnly),preferredSetId=set)
            val allCards=db.getPhraseTrainingCards(set,languageCode,phraseTrainingUserTextsOnly)
            val ids=availablePhraseEntries(all,headerVocabulary,allCards).mapTo(mutableSetOf()) { it.phraseId }
            val eligible=all.filter { it.id in ids }
            val words=db.getPhraseWordCardIds(eligible,headerVocabulary)
            eligible.associate { it.id to words[it.id].orEmpty() }
        }
    }
    @Composable fun seriesProgress(answer: HeaderAnswer?=null,extraRevision: Any?=null): ProgressPanel {
        val revision=listOf(attemptRevision,contentRevision,states,extraRevision)
        val now=clock.nowMillis()
        return when {
            isWordDrill -> remainingSeriesPanel((round.size-if(answer!=null) 1 else 0).coerceAtLeast(0),wordDrillTotal,
                "Дополнительная серия","Обычные задания после сопоставления. В длину входят перенесённые ранее ошибки.","training.wordDrill.remaining")
            voluntaryReview -> remainingSeriesPanel((round.size-if(answer!=null) 1 else 0).coerceAtLeast(0),initialCards.size,
                "Повторение выученных слов","Карточки выбранного словаря идут первыми, затем общая очередь повторения.","review.remaining")
            isPhraseTraining -> rememberPhraseSeriesPanel(db,headerPhraseWordIds,revision,schedulerConfig,now,answer)
            localTrainingSetId!=null -> rememberDictionaryProgressPanel(db,localTrainingSetId,localTrainingSetName,revision,schedulerConfig,now,answer)
            else -> rememberDailyProgressPanel(db,revision,now,answer,schedulerConfig)
        }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val writingCharacters = remember { loadWritingCharacters(context).associateBy { it.hanzi } }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
    var speechUnavailable by remember { mutableStateOf(false) }
    var activeSpeechId by remember { mutableStateOf<String?>(null) }
    var soundEnabled by remember(autoPronounce) { mutableStateOf(false) }
    var audioPlaybackPending by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                speechUnavailable = true
            } else {
                val languageStatus = engine?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                if (languageStatus == null || languageStatus == TextToSpeech.LANG_MISSING_DATA || languageStatus == TextToSpeech.LANG_NOT_SUPPORTED || languageStatus == TextToSpeech.ERROR) {
                    speechUnavailable = true
                } else {
                    textToSpeech = engine
                    soundEnabled = autoPronounce
                }
            }
        }
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    if (utteranceId == activeSpeechId) audioPlaybackPending = false
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    if (activeSpeechId != null && (utteranceId == activeSpeechId || utteranceId == "warmup-$activeSpeechId")) audioPlaybackPending = false
                }
            }
        })
        onDispose {
            activeSpeechId = null
            engine?.stop()
            engine?.shutdown()
        }
    }
    LaunchedEffect(speechUnavailable) {
        if (speechUnavailable) soundEnabled = false
    }
    fun pronounce(hanzi: String) {
        val engine = textToSpeech
        if (engine != null) {
            audioPlaybackPending = true
            val utteranceId = "hanzi-${System.nanoTime()}"
            activeSpeechId = utteranceId
            if (!speakChinese(engine, hanzi, speechWarmupEnabled, utteranceId)) audioPlaybackPending = false
        }
    }
    fun buildAllowedStack(candidates: Collection<ru.kuzmin.hanzi.training.ScheduledCard>, now: Long): List<ru.kuzmin.hanzi.training.ScheduledCard> {
        if (isWordDrill) return candidates.filter { it.cardId in wordDrillIds.orEmpty() && it.status == CardStatus.LEARNING }
        if (isPhraseTraining) {
            return candidates.asSequence()
                .filter { it.cardId in phraseTrainingCardIds }
                .sortedBy { it.cardId }
                .take(schedulerConfig.workingStackSize)
                .toList()
        }
        if (isLocalTraining) {
            val needsNewCard = candidates.count { it.cardId in localSetCardIds && it.status == CardStatus.LEARNING } < schedulerConfig.workingStackSize &&
                candidates.any { it.cardId in localSetCardIds && it.status == CardStatus.NEW }
            val priority = if (needsNewCard) db.getLocalPhraseNewCardPriorities(
                checkNotNull(localTrainingSetId), firstHskLevel, candidates, activeIds.toSet(),
            ) else emptyMap()
            val base = scheduler.buildLocalWorkingStack(candidates, localSetCardIds + activeIds, now, activeIds.toSet(), priority)
            val retries = db.loadDeferredDrillQueue().ordinary
            return ru.kuzmin.hanzi.training.prioritizeMatchingRetryStack(base,
                candidates + db.getScheduledCardsByIds(retries.map { it.cardId }), retries, schedulerConfig.workingStackSize)
        }
        // The database query must be made once. Calling it from filter's predicate
        // repeated the same SQLite work for every card in the scheduler state.
        val allowedCardIds = db.getAvailableTrainingCardIds(firstHskLevel, learningUserSetId)
        val priorityByCardId = cards.mapIndexed { index, card -> card.id to index }.toMap()
        val cardById = cards.associateBy { it.id }
        fun sameNonBlank(left: String, right: String): Boolean = left.isNotBlank() && left.normalized() == right.normalized()
        val base = scheduler.buildWorkingStack(
            candidates.filter { it.cardId in allowedCardIds || it.cardId in activeIds },
            now,
            priorityByCardId,
            reviewCardPriority = db.curriculumReviewRanks(now),
            currentActiveIds=activeIds.toSet(),
            conflicts = { left, right ->
                val leftCard = cardById[left.cardId]
                val rightCard = cardById[right.cardId]
                leftCard != null && rightCard != null && (
                    sameNonBlank(leftCard.hanzi, rightCard.hanzi) ||
                        sameNonBlank(leftCard.pinyin, rightCard.pinyin) ||
                        sameNonBlank(leftCard.translation, rightCard.translation)
                    )
            },
        )
        val retries = db.loadDeferredDrillQueue().ordinary
        return ru.kuzmin.hanzi.training.prioritizeMatchingRetryStack(base,
            candidates + db.getScheduledCardsByIds(retries.map { it.cardId }), retries, schedulerConfig.workingStackSize)
    }
    val contextPhrasePool = remember(languageCode, localTrainingSetId, isPhraseTraining, phraseTrainingUserTextsOnly, sessionTrainingPhrases, contentRevision) {
        if (isWordDrill || voluntaryReview) emptyList() else if (isPhraseTraining) sessionTrainingPhrases
        else if (localTrainingSetId == null) db.getAllPhrases(languageCode)
        else db.getContextTrainingPhrases(localTrainingSetId, languageCode)
    }
    val russianPhrasePool = remember(contextPhrasePool, languageCode, contentRevision) {
        if (languageCode == "ru") contextPhrasePool else if (localTrainingSetId == null) db.getAllPhrases("ru")
        else db.getContextTrainingPhrases(localTrainingSetId, "ru")
    }
    val bundledSetIds = remember(db, contentRevision) { db.getSets().filter { it.isReadOnly }.mapTo(mutableSetOf()) { it.id } }
    val userCardsOutsideHsk = remember(db, contentRevision) { db.getUserCardsOutsideHsk() }
    fun phrasePoolFor(card: HanziCard?, pool: List<DictionaryPhrase>): List<DictionaryPhrase> =
        ru.kuzmin.hanzi.training.filterMainTrainingPhrases(pool, card?.id, isLocalTraining,
            includeUserPhrasesInMainTraining, userCardsOutsideHsk, bundledSetIds)
    val commonTranslationPhrases = remember(db, contentRevision) { lazy { db.getContextTrainingPhrases(null, "ru") } }
    val translationSuccessTimes = remember(db) { db.getSentenceTranslationSuccessTimes().toMutableMap() }
    fun translationAllowed(phrase: DictionaryPhrase, now: Long) =
        translationRepeatAvailable(translationSuccessTimes[phraseContentKey(phrase.content)] ?: 0L, now)
    fun availableContextExercises(card: HanziCard?, pool: List<DictionaryPhrase>, vocabulary: PhraseVocabulary): List<ExerciseType> {
        val ordinary = availableContextExerciseTypes(card, phrasePoolFor(card, pool), vocabulary)
        if (card == null) return ordinary
        val now = clock.nowMillis()
        val translation = linkedPhrases(card, phrasePoolFor(card, russianPhrasePool), ExerciseType.SENTENCE_TRANSLATION).any {
            translationAllowed(it, now) && translationExerciseAvailable(it.translation) && phraseCanBeRead(it, vocabulary)
        }
        return contextExerciseTypes.filter { if (it == ExerciseType.SENTENCE_TRANSLATION) translation else it in ordinary }
    }
    val reviewHistoryCache = remember(db) { mutableMapOf<Long, List<ExerciseAnswerStats>>() }
    fun reviewHistoryFor(card: HanziCard?, source: Map<Long, ScheduledCard>): List<ExerciseAnswerStats>? {
        if (card == null || source[card.id]?.reviewFirstPending != true || isPhraseTraining) return null
        val missing = (source.values.filter { it.reviewFirstPending && it.status == CardStatus.LEARNING }.map { it.cardId } + card.id)
            .distinct().filterNot(reviewHistoryCache::containsKey)
        if (missing.isNotEmpty()) {
            val loaded = db.getReviewExerciseHistory(missing)
            missing.forEach { reviewHistoryCache[it] = loaded[it].orEmpty() }
        }
        return reviewHistoryCache[card.id].orEmpty()
    }
    fun masteryTypesFor(card: HanziCard, sourceCards: List<HanziCard>, sourceStates: Map<Long,ScheduledCard>,
        audio: Boolean, writable: Set<String>, contexts: List<ExerciseType>): Set<ExerciseType> {
        val result = ExerciseType.entries.filterTo(mutableSetOf()) { candidate ->
            !candidate.isWordMatching() && (!candidate.isContextExercise() || candidate in contexts || isWordDrill) &&
                (!candidate.isAudioExercise() || audio) &&
                (candidate != ExerciseType.WRITE_HANZI || card.hanzi.any { it.toString() in writable }) &&
                isUnambiguousExercise(card,sourceCards,candidate)
        }
        if(!isWordDrill) {
            val pool=sourceCards.filter { it.id in activeIds && sourceStates[it.id]?.status == CardStatus.LEARNING }
            val eligible=db.getStandaloneMatchingEligibleIds(pool.map { it.id }) + card.id
            for(candidate in listOf(ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH)) {
                if(wordMatchingCandidates(matchingSelectionCards(pool.filter { it.id in eligible },candidate==ExerciseType.WORD_PINYIN_MATCH),card.id).size >= ru.kuzmin.hanzi.training.WORD_MATCHING_PAIR_COUNT)
                    result += candidate
            }
        }
        return result
    }
    fun trainingExerciseType(
        card: HanziCard?, cards: List<HanziCard>, previous: ExerciseType?,
        audioExercisesEnabled: Boolean = false, writableHanzi: Set<String> = emptySet(),
        contextExercises: List<ExerciseType> = emptyList(),
        priorityStates: Map<Long, ScheduledCard> = states,
        allowMatching: Boolean = true,
    ): ExerciseType {
        if (isWordDrill || voluntaryReview) return exerciseTypeFor(card, cards, previous, audioExercisesEnabled,
            if (voluntaryReview) emptySet() else writableHanzi, firstReviewHistory = reviewHistoryFor(card, priorityStates))
        if (!isPhraseTraining && card != null && db.loadDeferredDrillQueue().ordinary.any {
                it.cardId == card.id && (it.remainingAnswers == 0 || activeIds.size == 1) })
            return ExerciseType.HANZI_TO_TRANSLATION
        if (!isPhraseTraining && card != null) {
            val masteryTypes = masteryTypesFor(card,cards,priorityStates,audioExercisesEnabled,writableHanzi,contextExercises)
            db.setMasteryTypes(card.id, masteryTypes)
            val matchingPool = if (allowMatching && masteryTypes.any { it.isWordMatching() }) {
                standaloneMatchingCards(cards, priorityStates, activeIds, db.getStandaloneMatchingEligibleIds(activeIds))
            } else emptyList()
            val candidates = masteryTypes.filter { candidate ->
                !candidate.isWordMatching() || allowMatching && standaloneMatchingAvailable(
                    matchingPool, card.id, candidate == ExerciseType.WORD_PINYIN_MATCH)
            }
            val history = db.rotationHistory(card.id)
            val now = clock.nowMillis()
            val dayStart = StatisticsPeriods(now).start(1)
            fun choose(types: Collection<ExerciseType>) = ru.kuzmin.hanzi.training.selectRotatingExercise(
                types, history.answers, now, dayStart, history.currentOrdinal, previous)?.type
            val chosen = choose(candidates)
            if (chosen == ExerciseType.SENTENCE_STEPS) {
                val vocabulary = wordVocabulary(activeIds, priorityStates)
                val known = db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode)
                val canMakeQuestion = linkedPhrases(card, phrasePoolFor(card, contextPhrasePool), chosen).any { phrase ->
                    val words = phraseAssemblyWords(phrase, vocabulary) ?: return@any false
                    val linked = db.getCardsByIds(phrase.linkedCardIds, languageCode)
                    ru.kuzmin.hanzi.training.sequentialPhraseAvailable(words, linked, known)
                }
                if (!canMakeQuestion) return choose(candidates - chosen) ?: ExerciseType.HANZI_TO_TRANSLATION
            }
            if (chosen != null) return chosen
        }
        return exerciseTypeFor(card, cards, previous, audioExercisesEnabled, writableHanzi, contextExercises,
            firstReviewHistory = reviewHistoryFor(card, priorityStates))
    }

    LaunchedEffect(Unit) {
        if (voluntaryReview) {
            round = initialCards.map { it.id }.filter { states[it]?.isAvailableForVoluntaryReview(clock.nowMillis()) == true }
            activeIds = round
            type = trainingExerciseType(round.firstOrNull()?.let { id -> cards.find { it.id == id } }, cards, null)
            initialized = true
            return@LaunchedEffect
        }
        if (isWordDrill) {
            val savedDrill = db.loadDeferredDrillQueue()
            val ids = savedDrill.seriesIds ?: wordDrillIds.orEmpty()
            val stored = db.getScheduledCardsByIds(ids).map {
                if (it.status == CardStatus.NEW || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= clock.nowMillis()) scheduler.beginCycle(it) else it
            }
            db.saveScheduledCards(stored)
            states = states + stored.associateBy { it.cardId }
            activeIds = stored.map { it.cardId }
            cards = loadQueueCards(activeIds)
            round = ids.filter { it in activeIds }
            type = savedDrill.active.firstOrNull()?.takeIf { it.cardId == round.firstOrNull() }?.exerciseType
                ?: trainingExerciseType(round.firstOrNull()?.let { id -> cards.find { it.id == id } }, cards, null,
                writableHanzi = writingCharacters.keys)
            initialized = true
            return@LaunchedEffect
        }
        if (isPhraseTraining) {
            // Phrase sessions already have a prepared queue. Do not construct or
            // persist a word-scheduler stack just to choose their first question.
            phraseQueue = initialPhraseQueue
            val savedDrill = db.loadDeferredDrillQueue().seriesIds
            if (!savedDrill.isNullOrEmpty()) {
                val anchor = savedDrill.first()
                phraseMatchingQueue = PhraseMatchingQueue(listOf(anchor), emptyList(), listOf(anchor), emptyList(), savedDrill)
            }
            if (savedDrill != null && savedDrill.isEmpty()) db.saveDeferredDrillQueue(db.loadDeferredDrillQueue().endSeries())
            type = ExerciseType.SENTENCE_ORDER
            initialized = true
            return@LaunchedEffect
        }
        val previewContextExercises = CONTEXT_EXERCISES_DEBUG_MODE && contextPhrasePool.isNotEmpty()
        val saved = if (isLocalTraining) null else db.getTrainingSession()
        activeIds=saved?.activeCardIds.orEmpty()
        sentenceRetryPhraseId = saved?.sentenceRetryPhraseId
        val savedBoard = saved?.matchingBoard
        if (saved?.phraseMatchingQueue != null) {
            val pending = saved.phraseMatchingQueue
            val ids = (pending.wordIds + pending.shownIds + savedBoard?.wordOrder.orEmpty()).distinct()
            phraseMatchingCards = db.getCardsByIds(ids, languageCode)
            states = states + db.getScheduledCardsByIds(ids).associateBy { it.cardId }
            phraseMatchingQueue = savedBoard?.let { pending.start(it, phraseMatchingCards) }
                ?: pending.withoutShownAliases(phraseMatchingCards)
            if (pending.drillRemainingIds != null) db.loadDeferredDrillQueue().seriesIds?.let { ids ->
                phraseMatchingQueue = phraseMatchingQueue?.copy(drillRemainingIds = ids)
            }
            matchingBoard = savedBoard
            round = saved.roundCardIds
            if (saved.exerciseType.isAssemblyExercise()) {
                round.firstOrNull()?.let { deferredFailedExercises = mapOf(it to saved.exerciseType) }
            }
            val stack=buildAllowedStack(states.values,clock.nowMillis())
            db.saveScheduledCards(stack)
            states=states+stack.associateBy { it.cardId }
            activeIds=stack.map { it.cardId }
            correctStreak = saved.correctStreak
            persistSession(saved.copy(activeCardIds=activeIds))
            initialized = true
            return@LaunchedEffect
        }
        if (saved?.exerciseType?.isWordMatching() == true && savedBoard != null &&
            (savedBoard.wordOrder - savedBoard.matched).all { states[it]?.status == CardStatus.LEARNING }) {
            val content = db.getCardsByIds(savedBoard.wordOrder, languageCode)
            if (content.size == savedBoard.wordOrder.size) {
                matchingBoard = savedBoard
                activeIds=(savedBoard.wordOrder+activeIds).distinct().filter { states[it]?.status==CardStatus.LEARNING }
                    .take(schedulerConfig.workingStackSize)
                val stack=buildAllowedStack(states.values,clock.nowMillis())
                db.saveScheduledCards(stack)
                states=states+stack.associateBy { it.cardId }
                activeIds=stack.map { it.cardId }
                cards = loadQueueCards(activeIds + savedBoard.wordOrder)
                round = (saved.roundCardIds + savedBoard.wordOrder).distinct().filter { id -> cards.any { it.id == id } }
                correctStreak = saved.correctStreak
                type = saved.exerciseType
                persistSession(saved.copy(activeCardIds=activeIds))
                initialized = true
                return@LaunchedEffect
            }
        }
        if (saved != null && saved.roundCardIds.any { id -> cards.any { it.id == id } }) {
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            states = states + stack.associateBy { it.cardId }
            db.saveScheduledCards(stack)
            activeIds = stack.map { it.cardId }
            cards = loadQueueCards(activeIds)
            round = saved.roundCardIds.filter { id -> id in activeIds }
            if (round.isEmpty()) round = scheduler.nextRound(activeIds, null, Random(0))
            correctStreak = saved.correctStreak
            val savedCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
            val availableContext = availableContextExercises(savedCard, contextPhrasePool, knownPhraseCards)
            type = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (previewContextExercises) {
                nextContextExerciseType(null, savedCard, phrasePoolFor(savedCard, contextPhrasePool), knownPhraseCards)
                    ?: trainingExerciseType(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isContextExercise() && saved.exerciseType !in availableContext) {
                trainingExerciseType(savedCard, cards, null, audioExercisesEnabled = soundEnabled && textToSpeech != null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isAudioExercise() && !(soundEnabled && textToSpeech != null)) {
                trainingExerciseType(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType == ExerciseType.HANZI_TO_TONES &&
                (savedCard == null || !canBuildToneExercise(savedCard.pinyin))) {
                trainingExerciseType(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else {
                if (saved.exerciseType.isWordMatching()) trainingExerciseType(savedCard, cards, null,
                    soundEnabled && textToSpeech != null, writingCharacters.keys, availableContext) else saved.exerciseType
            }
        } else {
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            states = states + stack.associateBy { it.cardId }
            db.saveScheduledCards(stack)
            activeIds = stack.map { it.cardId }
            cards = loadQueueCards(activeIds)
            round = if (isPhraseTraining) emptyList() else scheduler.nextRound(activeIds, null, Random(0))
            val startingCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
            val availableContext = availableContextExercises(startingCard, contextPhrasePool, knownPhraseCards)
            val startingType = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (previewContextExercises) {
                nextContextExerciseType(null, startingCard, phrasePoolFor(startingCard, contextPhrasePool), knownPhraseCards)
                    ?: trainingExerciseType(startingCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else trainingExerciseType(
                startingCard, cards, null,
                audioExercisesEnabled = soundEnabled && textToSpeech != null,
                writableHanzi = writingCharacters.keys,
                contextExercises = availableContext,
            )
            type = startingType
        }
        if (sentenceRetryPhraseId == null) {
            val retry = db.loadDeferredDrillQueue().ordinary.firstOrNull { it.cardId in activeIds &&
                (it.remainingAnswers == 0 || activeIds.size == 1) }
            if (retry != null) {
                round = listOf(retry.cardId) + round.filterNot { it == retry.cardId }
                type = ExerciseType.HANZI_TO_TRANSLATION
            }
        }
        if(!isLocalTraining) persistSession(TrainingSession(type,round,correctStreak,sentenceRetryPhraseId=sentenceRetryPhraseId))
        initialized = true
    }

    if (!initialized) return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    if (voluntaryReview && round.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BackButton(onBack)
            Text(tr("Повторение завершено", "Review complete"), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag("review.completed"))
            Text(tr("Выученных карточек для повторения больше нет.", "No more learned cards to review."))
        }
        return
    }
    if (isWordDrill && round.isEmpty()) {
        LaunchedEffect(Unit) { onWordDrillProgress(emptyList()) }
        return
    }

    if (showLocalWordsCompleted) AlertDialog(
        onDismissRequest = { showLocalWordsCompleted = false },
        modifier = Modifier.testTag("training.local.completed"),
        title = { Text(tr("Словарь выучен", "Dictionary learned")) },
        text = { Text(tr(
            "Все слова словаря «${localTrainingSetName.orEmpty()}» выучены. Сейчас нет слов для изучения или повторения.",
            "All words in “${localTrainingSetName.orEmpty()}” are learned. No words need learning or review right now.",
        )) },
        confirmButton = { TextButton(onClick = { showLocalWordsCompleted = false; onBack() }) {
            Text(tr("К словарям", "Back to dictionaries"))
        } },
        dismissButton = { TextButton(onClick = { showLocalWordsCompleted = false }) {
            Text(tr("Продолжить тренировку", "Continue training"))
        } },
    )

    var matchingSeenIds by remember { mutableStateOf(emptySet<Long>()) }
    fun followupStates(): List<ScheduledCard> {
        val common=db.getScheduledTrainingCards(firstHskLevel)
        return (if(localTrainingSetId==null) common else
            db.getLocalScheduledTrainingCards(localTrainingSetId,includeLearned=true)+common).distinctBy { it.cardId }
    }
    fun loadPhraseMatchingFillers(excludedIds: Collection<Long>, stackIds: Collection<Long>, planning: Boolean = false): List<HanziCard> {
        val stored = followupStates()
        val reservedNewIds = if (planning) stored.filter { it.status == CardStatus.NEW }.mapTo(hashSetOf()) { it.cardId } else emptySet()
        // Only active/due words use the latest-answer priority. Reading that
        // history for every new or learned card cannot affect the ordering.
        val now = clock.nowMillis()
        val priorityIds = stored.filter { it.status == CardStatus.LEARNING ||
            it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }.map { it.cardId }
        val ids = orderedPhraseMatchingFillers(stored, db.getPhraseMatchingPreferredIds(priorityIds),
            localSetCardIds, db.getMatchingLastSeen(stored.map { it.cardId }), matchingSeenIds, now)
            .filter { it !in excludedIds && it !in reservedNewIds }
        val loaded = db.getCardsByIds(ids, languageCode).associateBy { it.id }
        return ids.mapNotNull(loaded::get)
    }
    val pendingPhraseMatch = phraseMatchingQueue
    if (pendingPhraseMatch != null) {
        fun followupResumeType() = round.firstOrNull()?.let { deferredFailedExercises[it] } ?: ExerciseType.WORD_MATCH
        fun saveFollowup() {
            if (!isLocalTraining) persistSession(TrainingSession(followupResumeType(), round, correctStreak,
                matchingBoard, phraseMatchingQueue, sentenceRetryPhraseId))
        }
        fun finishPhraseMatchingField(startDrill: Boolean = true) {
            if (startDrill && ru.kuzmin.hanzi.training.shouldStartMatchingDrill(isPhraseTraining, wordExercisesAfterMatching)) {
                val board = matchingBoard
                val count = board?.wordOrder.orEmpty().count { it !in pendingPhraseMatch.requiredIds }
                val stored = followupStates().filter { it.status == CardStatus.LEARNING ||
                    it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= clock.nowMillis() }
                val excludedWords = db.getCardsByIds(board?.wordOrder.orEmpty(), languageCode).map(::phraseMatchingWordKey).toSet()
                val excluded = db.getCardsByIds(stored.map { it.cardId }, languageCode)
                    .filter { phraseMatchingWordKey(it) in excludedWords }.map { it.id }.toSet()
                val drill = postMatchingDrillIds(stored, excluded, localSetCardIds,
                    db.getMatchingLastSeen(stored.map { it.cardId }), count, clock.nowMillis())
                val planned = db.withAnswerTransaction {
                    val next = db.loadDeferredDrillQueue().beginSeries(drill)
                    db.saveDeferredDrillQueue(next)
                    phraseMatchingQueue = pendingPhraseMatch.copy(drillRemainingIds = next.seriesIds,drillTotal=next.seriesIds?.size)
                    saveFollowup()
                    next.seriesIds.orEmpty()
                }
                if (planned.isNotEmpty()) {
                    return
                }
            }
            val storedDrill = db.loadDeferredDrillQueue()
            if ((isPhraseTraining || pendingPhraseMatch.drillRemainingIds != null) && !storedDrill.seriesIds.isNullOrEmpty())
                db.saveDeferredDrillQueue(storedDrill.endSeries())
            if (!isPhraseTraining) {
                val queue = db.loadDeferredDrillQueue()
                val retryStates = db.getScheduledCardsByIds(queue.ordinary.map { it.cardId })
                val learned = learnedMatchingWordIds(retryStates, clock.nowMillis())
                if (learned.isNotEmpty()) db.saveDeferredDrillQueue(queue.copy(ordinary = queue.ordinary.filterNot { it.cardId in learned }))
            }
            if (pendingPhraseMatch.remainingIds.isNotEmpty()) {
                phraseMatchingQueue = pendingPhraseMatch.copy(drillRemainingIds = null)
                matchingBoard = null
                saveFollowup()
                return
            }
            phraseMatchingQueue = null
            matchingBoard = null
            phraseMatchingCards = emptyList()
            if (isPhraseTraining) {
                if (localTrainingMode == LocalTrainingMode.NEW_PHRASES) {
                    val learned = db.getLearnedPhraseIds(phraseQueue.map { it.phraseId })
                    phraseQueue = phraseQueue.filter { it.phraseId !in learned }
                }
                type = ExerciseType.SENTENCE_ORDER
            } else if (followupResumeType().isAssemblyExercise()) {
                // Matching must not replace the retry of an incorrectly assembled phrase.
                cards = loadQueueCards(round)
                type = followupResumeType()
                deferredFailedExercises = deferredFailedExercises - round.first()
                if (!isLocalTraining) persistSession(TrainingSession(type, round, correctStreak, sentenceRetryPhraseId = sentenceRetryPhraseId))
            } else {
                val stack = buildAllowedStack(states.values, clock.nowMillis())
                db.saveScheduledCards(stack)
                states = states + stack.associateBy { it.cardId }
                activeIds = stack.map { it.cardId }
                cards = loadQueueCards(activeIds)
                round = round.filter { it in activeIds }.ifEmpty { scheduler.nextRound(activeIds, null, Random(System.nanoTime())) }
                db.loadDeferredDrillQueue().ordinary.firstOrNull { it.cardId in activeIds &&
                    (it.remainingAnswers == 0 || activeIds.size == 1) }?.let { retry ->
                    round = listOf(retry.cardId) + round.filterNot { it == retry.cardId }
                }
                val next = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
                val vocabulary = wordVocabulary(activeIds)
                type = trainingExerciseType(next, cards, ExerciseType.WORD_MATCH, soundEnabled && textToSpeech != null,
                    writingCharacters.keys, availableContextExercises(next, contextPhrasePool, vocabulary))
                if (!isLocalTraining) persistSession(TrainingSession(type, round, correctStreak))
                deferredLocalCompletion?.let { before ->
                    if (localWordsCompletedAfterAnswer(localSetCardIds, before, states, clock.nowMillis())) showLocalWordsCompleted = true
                }
            }
            deferredLocalCompletion = null
            attemptRevision++
        }
        pendingPhraseMatch.drillRemainingIds?.let { drill ->
            if (drill.isEmpty() || !isPhraseTraining || !wordExercisesAfterMatching) {
                LaunchedEffect(pendingPhraseMatch) { finishPhraseMatchingField(startDrill = false) }
            } else key(matchingBoard?.wordOrder) {
                val drillCards = remember { db.getCardsByIds(drill, languageCode) }
                val drillStates = remember { db.getScheduledCardsByIds(drill) }
                val total=remember { pendingPhraseMatch.drillTotal ?: db.loadDeferredDrillQueue().seriesTotal ?: drill.size }
                Column(Modifier.fillMaxSize().testTag("training.wordDrill")) { Training(drillCards, drillStates, firstHskLevel, learningUserSetId, null, localTrainingSetName,
                    LocalTrainingMode.WORDS, false, emptyList(), PhraseVocabulary(emptyList()), schedulerConfig,
                    phraseCorrectAnswersRequired, autoPronounce, languageCode, db, clock, onBack, {},
                    matchWordsAfterPhrase = false, speechWarmupEnabled = speechWarmupEnabled,
                    wordExercisesAfterMatching = false, wordDrillIds = drill,
                    wordDrillTotal=total,
                    hanziFontMode = hanziFontMode,
                    queueContext = { ru.kuzmin.hanzi.training.TrainingQueueContext(
                        activeIds.filter { states[it]?.status == CardStatus.LEARNING }, round,
                        localTrainingSetName, isPhraseTraining) },
                    onWordDrillProgress = { remaining ->
                        val before = states
                        states = refillAfterAnswer(before, states + db.getScheduledCardsByIds(drillCards.map { it.id }).associateBy { it.cardId })
                        refreshPhraseAvailability(before, states)
                        drillCards.forEach { reviewHistoryCache.remove(it.id) }
                        checkLocalWordsCompleted(before, states)
                        phraseMatchingQueue = pendingPhraseMatch.copy(drillRemainingIds = remaining)
                        saveFollowup()
                    }) }
            }
            return
        }
        // Prepare each field from current persisted active cards. Phrase-only modes
        // do not build activeIds; they still need local and then global fillers.
        val fillerSnapshot = remember(pendingPhraseMatch.wordIds, pendingPhraseMatch.shownIds, matchingBoard?.wordOrder?.toSet(), languageCode) {
            val reservedIds = (pendingPhraseMatch.wordIds + pendingPhraseMatch.shownIds).distinct()
            val reserved = db.getCardsByIds(reservedIds, languageCode)
            val fillers = unusedPhraseMatchingFillers(loadPhraseMatchingFillers(reservedIds, activeIds), reserved)
            fillers.map { it.id } to (fillers + db.getCardsByIds(matchingBoard?.wordOrder.orEmpty(), languageCode)).distinctBy { it.id }
        }
        val fillerIds = fillerSnapshot.first
        val content = phraseMatchingContent(phraseMatchingCards, (fillerSnapshot.second + cards).distinctBy { it.id },
            pendingPhraseMatch.remainingIds, fillerIds, matchingBoard)
        if (advanceError != null) {
            Column(Modifier.padding(20.dp)) { BackButton(onBack); Text(advanceError!!, color = MaterialTheme.colorScheme.error) }
            return
        }
        WordMatchingExercise(
            cards = content,
            database = db,
            headerPanels={ board,revision ->
                val w=board.wordOrder.count { id ->
                    pendingPhraseMatch.sourceWords?.let { source -> content.firstOrNull { it.id==id }?.let { phraseMatchingWordKey(it) in source } }
                        ?: (id in pendingPhraseMatch.requiredIds)
                }
                val v=board.wordOrder.size-w
                ExercisePanels(if(isPhraseTraining) ProgressPanel("$w+$v","Состав сопоставления",
                    "Слов из фразы: $w\nДругих слов: $v\nСопоставлено пар: ${board.matched.size} / ${board.wordOrder.size}\n"+
                        "Другие слова включают отвлекающие варианты и добор. Длина следующей дополнительной серии определяется её фактическим планом и перенесёнными ошибками.")
                    else EmptyStatusPanel,seriesProgress(extraRevision=revision))
            },
            anchorId = null, board = matchingBoard, soundEnabled = soundEnabled && textToSpeech != null,
            onSoundToggle = { if (textToSpeech != null) soundEnabled = !soundEnabled else speechUnavailable = true },
            pronounce = ::pronounce, onBack = onBack,
            onReady = { board ->
                matchingBoard = board
                val introduced = db.getScheduledCardsByIds(board.wordOrder).map {
                    if (it.status == CardStatus.NEW) scheduler.beginCycle(it) else it
                }
                db.saveScheduledCards(introduced)
                states = states + introduced.associateBy { it.cardId }
                db.recordMatchingPresentation(board.wordOrder)
                matchingSeenIds = matchingSeenIds + board.wordOrder
                phraseMatchingQueue = pendingPhraseMatch.start(board, content)
                saveFollowup()
            },
            onPair = { left, right, after ->
                try {
                    val before = states
                    val streak = if (left == right) correctStreak + 1 else 0
                    val session = if (isLocalTraining) null else TrainingSession(followupResumeType(), round, streak, after, phraseMatchingQueue, sentenceRetryPhraseId)
                    val (nextStates, refresh) = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                        val updated = db.recordWordMatchingPair(left, right, scheduler, clock.nowMillis(), session, allowLearned = true)
                        if (left != right) {
                            var failures = db.loadDeferredDrillQueue()
                            listOf(left, right).distinct().forEach { id ->
                                failures = if (isPhraseTraining)
                                    failures.recordFailure(ru.kuzmin.hanzi.training.DeferredDrillItem(id, ExerciseType.HANZI_TO_TRANSLATION))
                                else failures.recordOrdinaryMatchingFailure(id)
                            }
                            db.saveDeferredDrillQueue(failures)
                        }
                        val next = refillAfterAnswer(before, before + updated.associateBy { it.cardId })
                        next to preparePhraseAvailability(before, next)
                    } }
                    states = nextStates
                    applyPhraseAvailability(refresh)
                    matchingBoard = after
                    correctStreak = streak
                    if (left == right) checkLocalWordsCompleted(before, states)
                    true
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                } catch (error: Exception) {
                    Log.e("HanziTraining", "Could not save phrase matching pair", error)
                    false
                }
            },
            onNext = { if (matchingBoard?.complete == true) finishPhraseMatchingField() },
            onUnavailable = { advanceError = "Не удалось подготовить переводы слов фразы. Выйдите из тренировки и проверьте карточки." },
            requiredIds = pendingPhraseMatch.remainingIds,
            correctAnswersRequired = schedulerConfig.correctAnswersPerCycle,
            reviewStartingCorrectAnswers = schedulerConfig.reviewStartingCorrectAnswers,
            aiTemplates = aiTemplates,
            aiExpressions = { ru.kuzmin.hanzi.training.aiWordExpressions(db.getCardsByIds(it.map { card -> card.id })) },
            correctCounts = matchingCycleCorrectCounts(states.values, schedulerConfig.correctAnswersPerCycle, clock.nowMillis(), schedulerConfig.reviewStartingCorrectAnswers),
            learnedIds = learnedMatchingWordIds(states.values, clock.nowMillis()),
            hanziFontMode = hanziFontMode,
            previouslyCorrectIds = remember(matchingBoard?.wordOrder?.toSet(), content) {
                db.getCardsByIds(matchingBoard?.wordOrder.orEmpty())
                    .filter { it.correctAnswers > 0 }.mapTo(mutableSetOf()) { it.id }
            },
        )
        return
    }

    val currentId = if (isPhraseTraining) phraseQueue.firstOrNull()?.cardId else round.firstOrNull()
    val currentCard = currentId?.let { id -> cards.firstOrNull { it.id == id } }
    if (currentCard == null) {
        if (isPhraseTraining && cards.isNotEmpty()) {
            LaunchedEffect(Unit) { onPhraseTrainingCompleted() }
        }
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BackButton(onBack)
            Text(
                localTrainingSetName?.let { tr("Тренировка: $it", "Training: $it") } ?: tr("Тренировка", "Training"),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (isPhraseTraining && cards.isEmpty() && localTrainingPhrases.isNotEmpty()) tr(
                    "Фразы найдены: ${localTrainingPhrases.size}, но в каждой пока есть слова, ещё не введённые в обучение. Сначала запустите «Учить → Слова» для этого словаря. После введения всех слов предложения его фраза станет доступна.",
                    "Phrases found: ${localTrainingPhrases.size}, but each still contains words not yet introduced into learning. Start Learn → Words for this dictionary first. A phrase becomes available once all its words have entered learning.",
                )
                else if (isPhraseTraining && cards.isEmpty()) "В этом словаре пока нет карточек со связанными фразами."
                else if (cards.isEmpty()) "Для выбранного уровня пока нет карточек."
                else if (currentId != null || activeIds.isNotEmpty()) tr(
                    "Не удалось загрузить следующую карточку. Выйдите из тренировки и откройте её снова. Прогресс сохранён.",
                    "Could not load the next card. Leave training and open it again. Your progress is saved.",
                )
                else "Все активные карточки ожидают следующего повторения.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    if (type.isWordMatching() && !isPhraseTraining) {
        val matchingType = type
        val boardCards = matchingBoard?.wordOrder.orEmpty().toSet()
        val ordinaryFillers = remember(matchingBoard?.wordOrder?.toSet(), activeIds, cards, languageCode) {
            val eligible = db.getStandaloneMatchingEligibleIds(activeIds)
            standaloneMatchingCards(cards, states, activeIds, eligible)
        }
        val availableIds = ordinaryFillers.map { it.id }.filter { states[it]?.status?.let { status -> status == CardStatus.LEARNING } ?: true }.toSet()
        val ordinaryCards = (ordinaryFillers + cards.filter { it.id in boardCards }).distinctBy { it.id }
        fun finishMatchingBoard(unavailable: Boolean = false) {
            val played = matchingBoard?.matched.orEmpty()
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            db.saveScheduledCards(stack)
            states = states + stack.associateBy { it.cardId }
            activeIds = stack.map { it.cardId }
            cards = loadQueueCards(activeIds)
            val remaining = round.filter { it !in played && it in activeIds }
            round = remaining.ifEmpty { scheduler.nextRound(activeIds, currentId, Random(System.nanoTime())) }
            val next = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val vocabulary = wordVocabulary(activeIds)
            type = trainingExerciseType(next, cards, matchingType, soundEnabled && textToSpeech != null,
                writingCharacters.keys, availableContextExercises(next, contextPhrasePool, vocabulary),
                allowMatching = !unavailable)
            matchingBoard = null
            if (!isLocalTraining) persistSession(TrainingSession(type, round, correctStreak))
            attemptRevision++
        }
        WordMatchingExercise(
            cards = ordinaryCards.filter { it.id in boardCards || it.id in availableIds },
            database = db,
            headerPanels={ _,revision -> ExercisePanels(EmptyStatusPanel,seriesProgress(extraRevision=revision)) },
            anchorId = currentId, board = matchingBoard, soundEnabled = soundEnabled && textToSpeech != null,
            onSoundToggle = { if (textToSpeech != null) soundEnabled = !soundEnabled else speechUnavailable = true },
            pronounce = ::pronounce, onBack = onBack,
            onReady = { board ->
                matchingBoard = board
                states = states + db.getScheduledCardsByIds(board.wordOrder).associateBy { it.cardId }
                db.recordMatchingPresentation(board.wordOrder)
                matchingSeenIds = matchingSeenIds + board.wordOrder
                if (!isLocalTraining) persistSession(TrainingSession(matchingType, round, correctStreak, board))
            },
            onPair = { left, right, after ->
                try {
                    val before = states
                    val streak = if (left == right) correctStreak + 1 else 0
                    val session = if (isLocalTraining) null else TrainingSession(matchingType, round, streak, after)
                    states = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                        val updated = db.recordWordMatchingPair(left, right, scheduler, clock.nowMillis(), session, exerciseType = matchingType)
                        refillAfterAnswer(before, before + updated.associateBy { it.cardId })
                    } }
                    if (left == right) checkLocalWordsCompleted(before, states)
                    correctStreak = streak
                    matchingBoard = after
                    true
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                } catch (error: Exception) {
                    Log.e("HanziTraining", "Could not save matching pair", error)
                    false
                }
            },
            onUnavailable = { finishMatchingBoard(unavailable = true) },
            onNext = { if (matchingBoard?.complete == true) finishMatchingBoard() },
            correctCounts = matchingCycleCorrectCounts(states.values, schedulerConfig.correctAnswersPerCycle, clock.nowMillis(), schedulerConfig.reviewStartingCorrectAnswers),
            learnedIds = learnedMatchingWordIds(states.values, clock.nowMillis()),
            pinyinMode = matchingType == ExerciseType.WORD_PINYIN_MATCH,
            correctAnswersRequired = schedulerConfig.correctAnswersPerCycle,
            reviewStartingCorrectAnswers = schedulerConfig.reviewStartingCorrectAnswers,
            aiTemplates = aiTemplates,
            aiExpressions = { ru.kuzmin.hanzi.training.aiWordExpressions(db.getCardsByIds(it.map { card -> card.id })) },
            hanziFontMode = hanziFontMode,
            previouslyCorrectIds = remember(matchingBoard?.wordOrder?.toSet(), ordinaryCards) {
                db.getCardsByIds(matchingBoard?.wordOrder.orEmpty())
                    .filter { it.correctAnswers > 0 }.mapTo(mutableSetOf()) { it.id }
            },
        )
        return
    }

    // The answers must stay unchanged after a choice triggers recomposition.
    val wordFontAllowed = !type.isContextExercise() && type != ExerciseType.WRITE_HANZI
    val handwrittenWord = remember(currentId, type, attemptRevision, hanziFontMode) {
        wordFontAllowed && handwrittenHanzi(hanziFontMode,
            hanziFontMode != HanziFontMode.MIXED || db.getCardsByIds(listOf(currentId)).any { it.correctAnswers > 0 }, Random.nextBoolean())
    }
    val wordFont = if (!wordFontAllowed) null else if (handwrittenWord) HandwrittenHanziFont else FontFamily.Default
    val sameSetCards = remember(currentId, languageCode, contentRevision) { db.getCardsFromSameSet(currentId, languageCode) }
    val fallbackAnswerCards = remember(db, languageCode, contentRevision) { lazy {
        (db.getKnownPhraseCards(1, emptySet(), languageCode) + db.getTrainingCards(1, languageCode)).distinctBy { it.id }
    } }
    val excludedDistractorHanzi = remember(isWordDrill, initialCards) {
        if (isWordDrill) initialCards.mapTo(mutableSetOf()) { ru.kuzmin.hanzi.data.cardHanziKey(it.hanzi) } else emptySet()
    }
    val rotationCards = cards.filter { it.id in activeIds }
    val phrasePool = phrasePoolFor(currentCard, contextPhrasePool)
    val currentRussianPhrasePool = phrasePoolFor(currentCard, russianPhrasePool)
    val knownPhraseCards = remember(firstHskLevel, activeIds, states, languageCode, isPhraseTraining, cards, sessionPhraseVocabulary) {
        if (voluntaryReview) PhraseVocabulary() else if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
    }
    val contextExercisePreview = !isWordDrill && CONTEXT_EXERCISES_DEBUG_MODE && phrasePool.isNotEmpty()
    val phrasePresentationCounts = remember(currentId, type) { db.getPhrasePresentationCounts() }
    var phraseOrderProgressRevision by remember { mutableIntStateOf(0) }
    val phraseOrderStreaks = remember(phraseOrderProgressRevision) { db.getSentenceOrderLevels() }
    val fullAssemblyPhraseIds = remember(phraseOrderProgressRevision) { db.getFullAssemblyPhraseIds() }
    var phraseLearningProgressRevision by remember { mutableIntStateOf(0) }
    val phraseLearningStreaks = remember(phraseLearningProgressRevision) { db.getPhraseLearningStreaks() }
    val phrasesById = remember(phrasePool) { phrasePool.associateBy { it.id } }
    val phraseTrainingPhrase = if (isPhraseTraining) phraseQueue.firstOrNull()?.let { entry ->
        phrasesById[entry.phraseId]
    } else null
    // Freeze the random template and choices until the next attempt, including after Check.
    var retainedQuestion by remember(currentId, type, attemptRevision) { mutableStateOf<TrainingQuestion?>(null) }
    val sequentialRequest = remember(currentId, type, attemptRevision, activeIds, phrasePool, knownPhraseCards,
        phrasePresentationCounts, phraseTrainingPhrase, isPhraseTraining, contentRevision, languageCode) { Any() }
    val activeSnapshot = activeIds.toSet()
    val sequentialPrepared by produceState<Pair<Any, TrainingQuestion?>?>(null, sequentialRequest) {
        if (type == ExerciseType.SENTENCE_STEPS && retainedQuestion == null) {
            val prepared = withContext(Dispatchers.Default) {
                val candidates = if (isPhraseTraining) listOfNotNull(phraseTrainingPhrase)
                    else linkedPhrases(currentCard, phrasePool, ExerciseType.SENTENCE_STEPS)
                        .filter { phraseCanBeRead(it, knownPhraseCards) }
                val known by lazy { db.getKnownPhraseCards(firstHskLevel, activeSnapshot, languageCode) }
                candidates.sortedBy { phrasePresentationCounts[it.id] ?: 0 }.firstNotNullOfOrNull { phrase ->
                    val words = phraseWords(phrase, knownPhraseCards) ?: return@firstNotNullOfOrNull null
                    val linked = db.getCardsByIds(phrase.linkedCardIds, languageCode)
                    val steps = ru.kuzmin.hanzi.training.sequentialPhraseSteps(words, linked, known)
                        ?: return@firstNotNullOfOrNull null
                    TrainingQuestion(currentCard, ExerciseType.SENTENCE_STEPS, phrase.translation, phrase.content,
                        emptyList(), phrase = phrase, sequentialSteps = steps)
                }
            }
            value = sequentialRequest to prepared
        }
    }
    if (type == ExerciseType.SENTENCE_STEPS && retainedQuestion == null && sequentialPrepared?.first !== sequentialRequest) {
        return Box(Modifier.fillMaxSize()) {
            BackButton(onBack, Modifier.align(Alignment.TopStart).padding(20.dp))
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
    val question = remember(currentId, type, attemptRevision, cards, activeIds, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks, phraseTrainingPhrase, isPhraseTraining, sentenceRetryPhraseId, retainedQuestion, sequentialPrepared) {
        if (retainedQuestion != null) checkNotNull(retainedQuestion)
        else if (type == ExerciseType.SENTENCE_STEPS) {
            sequentialPrepared?.takeIf { it.first === sequentialRequest }?.second
                ?: if (isPhraseTraining && phraseTrainingPhrase != null)
                    makeContextQuestion(currentCard, ExerciseType.SENTENCE_ORDER, listOf(phraseTrainingPhrase), knownPhraseCards,
                        phrasePresentationCounts, phraseOrderStreaks, sentenceWordsOverride = phraseWords(phraseTrainingPhrase, knownPhraseCards))
                else makeQuestion(currentCard, rotationCards, sameSetCards, cards, ExerciseType.HANZI_TO_TRANSLATION,
                    fallbackAnswerCards = { fallbackAnswerCards.value })
        }
        else if (isPhraseTraining && phraseTrainingPhrase != null) {
            makeContextQuestion(currentCard, ExerciseType.SENTENCE_ORDER, listOf(phraseTrainingPhrase), knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks,
                sentenceWordsOverride = phraseWords(phraseTrainingPhrase, knownPhraseCards))
        } else if (type == ExerciseType.SENTENCE_ORDER && sentenceRetryPhraseId != null &&
            linkedPhrases(currentCard, phrasePool.filter { it.id == sentenceRetryPhraseId }, ExerciseType.SENTENCE_ORDER).isNotEmpty()) {
            makeContextQuestion(currentCard, type, phrasePool.filter { it.id == sentenceRetryPhraseId }, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks)
        } else if (type == ExerciseType.SENTENCE_TRANSLATION) {
            val eligible = linkedPhrases(currentCard, currentRussianPhrasePool, type).filter {
                phraseCanBeRead(it, knownPhraseCards) && translationExerciseAvailable(it.translation) &&
                    translationAllowed(it, clock.nowMillis())
            }
            val candidates = eligible.filter { sentenceRetryPhraseId == null || it.id == sentenceRetryPhraseId }.ifEmpty { eligible }
            val phrase = candidates.minWithOrNull(compareBy<DictionaryPhrase> { phrasePresentationCounts[it.id] ?: 0 }
                .thenBy { it.textKey }.thenBy { it.number })
            if (phrase == null) makeQuestion(currentCard, rotationCards, sameSetCards, cards, ExerciseType.HANZI_TO_TRANSLATION,
                fallbackAnswerCards = { fallbackAnswerCards.value }, excludedDistractorHanzi = excludedDistractorHanzi)
            else {
                val donorSet = localTrainingSetId ?: phrase.setId
                val task = makeTranslationTask(phrase.translation,
                    russianPhrasePool.filter { it.setId == donorSet && it.id != phrase.id }.map { it.translation },
                    { commonTranslationPhrases.value.filter { it.id != phrase.id }.map { it.translation } })
                TrainingQuestion(currentCard, type, phrase.content, task.words.joinToString(" "), emptyList(),
                    phrase = phrase, orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
            }
        } else makeQuestion(currentCard, rotationCards, sameSetCards, cards, type, soundEnabled && textToSpeech != null, writingCharacters.keys, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks,
            fallbackAnswerCards = { fallbackAnswerCards.value },
            excludedDistractorHanzi = excludedDistractorHanzi,
            writingCharacterFor = { characters ->
                val unfinished = db.consolidationPlan(currentCard.id, false).writing
                selectWritingCharacter(characters.filter { it in unfinished }.ifEmpty { characters }, db::getWritingProgress) {
                writingCharacters.getValue(it).strokes.size
            } }) { hanzi ->
            db.getWritingProgress(hanzi).requiredTailStrokes
        }
    }
    if (type == ExerciseType.SENTENCE_STEPS && question.type != type) {
        LaunchedEffect(question.type) { type = question.type }
        return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
    if(!isPhraseTraining && !voluntaryReview) {
        val availableTypes = remember(currentId,attemptRevision,contentRevision,soundEnabled,textToSpeech != null) {
            masteryTypesFor(currentCard,cards,states,soundEnabled && textToSpeech != null,writingCharacters.keys,
                availableContextExercises(currentCard,phrasePool,knownPhraseCards))
        }
        db.setMasteryTypes(currentCard.id,availableTypes)
    }
    val feedbackCard = cards.firstOrNull { it.id == question.card.id } ?: question.card
    val sequentialNavigation = remember(question) { SequentialPhraseNavigation() }
    val feedbackPhrase = (if (question.type == ExerciseType.SENTENCE_TRANSLATION) currentRussianPhrasePool else phrasePool)
        .firstOrNull { it.id == question.phrase?.id } ?: question.phrase
    val queuePhraseWordIds = remember(initialPhraseQueue, phrasesById, question.phrase?.id, localTrainingMode, attemptRevision) {
        if (localTrainingMode == LocalTrainingMode.NEW_PHRASES) db.getPhraseWordCardIds(
            initialPhraseQueue.mapNotNull { phrasesById[it.phraseId] }, knownPhraseCards)
        else question.phrase?.let { mapOf(it.id to it.linkedCardIds) }.orEmpty()
    }
    val linkedWordStates = remember(queuePhraseWordIds, attemptRevision) {
        db.getScheduledCardsByIds(queuePhraseWordIds.values.flatten().distinct()).associateBy { it.cardId }
    }
    fun advancePhraseQueue(queue: List<PhraseQueueEntry>, correct: Boolean,
        wordStates: Map<Long, ScheduledCard>): List<PhraseQueueEntry> {
        val current = queue.firstOrNull() ?: return emptyList()
        val tail = queue.drop(1)
        return when (localTrainingMode) {
            LocalTrainingMode.PHRASES -> if (correct) tail else {
                val alreadyQueued = tail.any { it.phraseId == current.phraseId }
                listOf(current) + tail + if (alreadyQueued) emptyList() else listOf(current)
            }
            LocalTrainingMode.NEW_PHRASES -> {
                val independentAssembly = sentenceRetryPhraseId != current.phraseId && question.sentenceOrderTask?.isFullAssembly == true
                val fullyAssembled = current.phraseId in fullAssemblyPhraseIds || independentAssembly
                val wordsLearned = phraseWordsLearned(queuePhraseWordIds[current.phraseId].orEmpty(),
                    (linkedWordStates + wordStates).values, clock.nowMillis())
                val next = advanceNewPhraseQueue(queue, correct, fullyAssembled && wordsLearned) { it.phraseId }
                if (!correct) next else {
                    val assembled = if (independentAssembly)
                        fullAssemblyPhraseIds + current.phraseId else fullAssemblyPhraseIds
                    val remaining = remainingNewPhraseIds(next.map { it.phraseId }, assembled, queuePhraseWordIds,
                        (linkedWordStates + wordStates).values, clock.nowMillis()).toSet()
                    next.filter { it.phraseId in remaining }
                }
            }
            LocalTrainingMode.WORDS -> tail
        }
    }
    // A phrase may disappear from a local training pool while a question is
    // already on screen (for example after its learned status changes). Do not
    // retain an impossible context-exercise type across recomposition.
    LaunchedEffect(currentId, type, question.type) {
        if (type != question.type) {
            val queue = if (isWordDrill) db.loadDeferredDrillQueue() else null
            val repeat = queue?.active?.firstOrNull()
            if (repeat?.cardId == currentId && repeat.exerciseType == type && queue.seriesIds != null) {
                val next = queue.finishSeriesAnswer(repeat.cardId, repeat.exerciseType, false)
                db.withAnswerTransaction { db.saveDeferredDrillQueue(next) }
                round = next.seriesIds.orEmpty()
                activeIds = round.distinct()
                val nextCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
                type = next.active.firstOrNull()?.takeIf { it.cardId == nextCard?.id }?.exerciseType
                    ?: trainingExerciseType(nextCard, cards, null, soundEnabled && textToSpeech != null, writingCharacters.keys)
                onWordDrillProgress(round)
            } else type = question.type
        }
    }
    val schedule = states[currentId]
    val fixedWordChoices = question.phrase == null && question.options.isNotEmpty() && question.type != ExerciseType.WRITE_HANZI
    var selected by remember(currentId, type, attemptRevision) { mutableStateOf<String?>(null) }
    var sequentialHadErrors by remember(currentId, type, attemptRevision) { mutableStateOf(false) }
    var writingCorrectCredit by remember(currentId, type, attemptRevision) { mutableIntStateOf(0) }
    fun rememberDrillFailure() {
        if (!isWordDrill) return
        val item = ru.kuzmin.hanzi.training.DeferredDrillItem(question.card.id, type)
        db.withAnswerTransaction { db.saveDeferredDrillQueue(db.loadDeferredDrillQueue().recordFailure(item)) }
    }
    LaunchedEffect(selected, writingCorrectCredit) {
        if (selected != null && (selected != question.correctAnswer || type == ExerciseType.WRITE_HANZI && writingCorrectCredit <= 0)) {
            rememberDrillFailure()
        }
    }
    var sentenceSlots by remember(currentId, type, attemptRevision) { mutableStateOf(ru.kuzmin.hanzi.training.SentenceSlots()) }
    val orderedTokens = sentenceSlots.chosen
    val isCorrect = selected == question.correctAnswer
    // Recording happens after the learner proceeds to the next question. Show
    // the pending result immediately after tapping "Check" as well.
    val displayedCycleCorrect = when {
        selected == null -> schedule?.cycleCorrect ?: 0
        type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1 -> schedule?.let { ru.kuzmin.hanzi.training.writingHintResult(it).cycleCorrect } ?: 0
        isCorrect -> (schedule?.cycleCorrect ?: 0) + 1
        isPhraseTraining -> schedule?.cycleCorrect ?: 0
        type == ExerciseType.SENTENCE_TRANSLATION -> schedule?.cycleCorrect ?: 0
        else -> 0
    }
    val scrollState = rememberScrollState()
    queuePreviewContext?.let { context -> TrainingQueueDialog(
        context, currentCard.id,
        repeatCurrent = !isWordDrill && !voluntaryReview && selected != null && !isCorrect &&
            !(type == ExerciseType.WRITE_HANZI && writingCorrectCredit in setOf(-1, -2)),
        currentCorrect = displayedCycleCorrect.takeIf { selected != null }, db = db, languageCode = languageCode,
        config = schedulerConfig, now = clock.nowMillis(), onDismiss = { queuePreviewContext = null },
    ) }
    if (showTrainingInfo) {
        val storedDetails = db.getCardLearningDetails(currentCard.id)
        val currentSchedule = states[currentCard.id]
        val pendingDetails = if (
            !isPhraseTraining && selected != null && question.type != ExerciseType.WRITE_HANZI &&
            currentSchedule?.status == CardStatus.LEARNING
        ) {
            val projected = if (type == ExerciseType.SENTENCE_TRANSLATION) {
                if (isCorrect) scheduler.answerPhraseMatching(currentSchedule, true, clock.nowMillis()) else currentSchedule
            } else if(type == ExerciseType.WRITE_HANZI || !type.isContextExercise()) {
                db.answerIndividual(scheduler,currentSchedule,isCorrect,clock.nowMillis(),type)
            } else scheduler.answer(db.prepareConsolidation(currentSchedule), isCorrect, clock.nowMillis())
            storedDetails.copy(
                schedule = projected,
                reviewDueInMillis = if (projected.status == CardStatus.REVIEW_WAITING) (projected.nextReviewAt - clock.nowMillis()).coerceAtLeast(0) else 0,
            )
        } else storedDetails
        CardInfoDialog(
        card = currentCard,
        details = pendingDetails,
        dictionaryNames = db.getCardSetNames(currentCard.id),
        stackPosition = activeIds.indexOf(currentCard.id).takeIf { it >= 0 }?.plus(1),
        safeForExercise = true,
        correctAnswersRequired = schedulerConfig.correctAnswersPerCycle,
        speechWarmupEnabled = speechWarmupEnabled,
        dismiss = { showTrainingInfo = false },
        )
    }
    fun refreshEditedContent() {
        cards = db.getCardsByIds(cards.map { it.id }, languageCode)
        if (isPhraseTraining) {
            sessionTrainingPhrases = uniquePhrasesByContent(db.getPhraseTrainingPhrases(
                checkNotNull(localTrainingSetId), languageCode, phraseTrainingUserTextsOnly), preferredSetId = localTrainingSetId)
            sessionPhraseVocabulary = PhraseVocabulary(db.getKnownPhraseCards(firstHskLevel, emptySet(), languageCode).map { it.hanzi })
            cards = loadQueueCards(db.getPhraseTrainingCards(localTrainingSetId, languageCode, phraseTrainingUserTextsOnly).map { it.id })
        }
        contentRevision++
        trainingEditError = null
    }
    editingTrainingCard?.let { original -> CardDialog(
        card = original,
        englishTranslation = db.getCardTranslation(original.id, AppLanguage.ENGLISH.code).orEmpty(),
        errorText = trainingEditError,
        dismiss = { editingTrainingCard = null; trainingEditError = null },
    ) { h, p, t, en, n, partOfSpeech ->
        try {
            val edited = original.copy(hanzi = h, pinyin = p, translation = t, note = n, partOfSpeech = partOfSpeech)
            if (original.isSystem) {
                val owner = localTrainingSetId?.takeIf { original.id in localSetCardIds }
                    ?: db.getSets().first { original.id in db.getSetCardIds(it.id) }.id
                db.updateSystemCard(owner, edited, en)
            } else {
                require(db.findCardsByHanzi(h).none { it.id != original.id && cardReadingKey(it.pinyin) == cardReadingKey(p) }) {
                    "Карточка с таким словом и пиньинем уже существует."
                }
                db.updateCard(edited)
                db.saveCardTranslation(original.id, AppLanguage.ENGLISH.code, en)
            }
            refreshEditedContent()
            editingTrainingCard = null
        } catch (error: IllegalArgumentException) { trainingEditError = error.message }
    } }
    editingTrainingPhrase?.let { original -> PhraseDialog(
        phrase = original, setId = original.setId,
        cards = (db.getCards(original.setId) + db.getCardsByIds(original.linkedCardIds)).distinctBy { it.id },
        dismiss = { editingTrainingPhrase = null; trainingEditError = null },
        save = { edited, ids ->
            db.savePhrase(edited, ids, if (question.type == ExerciseType.SENTENCE_TRANSLATION) "ru" else languageCode)
            refreshEditedContent()
            editingTrainingPhrase = null
        },
    ) }
    trainingImportSetId?.let { targetSetId -> ImportDialog(
        dismiss = { trainingImportSetId = null; trainingEditError = null },
        dictionaryName = db.getSets().firstOrNull { it.id == targetSetId }?.name,
        errorText = trainingEditError,
    ) { rows, correctTranslation ->
        try {
            db.importCardListRows(targetSetId, rows, correctTranslation)
            refreshEditedContent()
            trainingImportSetId = null
        } catch (error: Exception) { trainingEditError = error.message ?: "Не удалось импортировать список." }
    } }
    fun manageCurrentCard(action: CardManagementAction) {
        if (isAdvancing) return
        val cardId = currentId ?: return
        val now = clock.nowMillis()
        val stateBeforeChange = states
        val activeIdsBeforeChange = activeIds
        val roundBeforeChange = round
        val typeBeforeChange = type
        val deferredBeforeChange = deferredFailedExercises
        val audioExercisesEnabled = soundEnabled && textToSpeech != null
        showCardManagement = false
        showTrainingInfo = false
        isAdvancing = true
        advanceError = null
        scope.launch {
            try {
                val advance = withContext(Dispatchers.IO) {
                    val currentState = stateBeforeChange.getValue(cardId)
                    val changed = when (action) {
                        CardManagementAction.RETURN_TO_DICTIONARY -> scheduler.returnToNewQueue(currentState, now)
                        CardManagementAction.REVIEW_IN_EIGHT_DAYS -> scheduler.scheduleManualReview(
                            currentState, 8L * 24 * 60 * 60 * 1000, now,
                        )
                        CardManagementAction.REVIEW_IN_THIRTY_TWO_DAYS -> scheduler.scheduleManualReview(
                            currentState, 32L * 24 * 60 * 60 * 1000, now,
                        )
                    }
                    var nextStates = stateBeforeChange + (changed.cardId to changed)
                    reviewHistoryCache.remove(cardId)
                    db.saveScheduledCards(listOf(changed))
                    val stack = buildAllowedStack(nextStates.values, now)
                    nextStates = nextStates + stack.associateBy { it.cardId }
                    db.saveScheduledCards(stack)
                    val nextActiveIds = stack.map { it.cardId }
                    val nextCards = loadQueueCards(nextActiveIds)
                    val remaining = roundBeforeChange.drop(1).filter { it in nextActiveIds }
                    val nextRound = if (remaining.isNotEmpty()) remaining else {
                        scheduler.nextRound(nextActiveIds, cardId, Random(System.nanoTime()))
                    }
                    val nextCard = nextRound.firstOrNull()?.let { id -> nextCards.firstOrNull { it.id == id } }
                    val deferredAfterChange = deferredBeforeChange - cardId
                    val nextVocabulary = wordVocabulary(nextActiveIds,nextStates)
                    val availableContext = availableContextExercises(nextCard, contextPhrasePool, nextVocabulary)
                    val nextType = if (contextExercisePreview) {
                        nextContextExerciseType(typeBeforeChange, nextCard, phrasePoolFor(nextCard, contextPhrasePool), nextVocabulary)
                            ?: trainingExerciseType(nextCard, nextCards, typeBeforeChange, audioExercisesEnabled, writingCharacters.keys, availableContext, nextStates)
                    } else {
                        trainingExerciseType(nextCard, nextCards, typeBeforeChange, audioExercisesEnabled, writingCharacters.keys, availableContext, nextStates)
                    }
                    if (!isLocalTraining) persistSession(TrainingSession(nextType, nextRound, correctStreak,activeCardIds=nextActiveIds))
                    TrainingAdvance(nextStates, nextActiveIds, nextRound, nextType, correctStreak, deferredAfterChange, cards = nextCards)
                }
                advance.cards?.let { cards = it }
                sentenceRetryPhraseId = null // Explicit card management abandons its pending correction.
                states = advance.states
                activeIds = advance.activeIds
                round = advance.round
                type = advance.exerciseType
                deferredFailedExercises = advance.deferredFailedExercises
            } catch (error: Exception) {
                Log.e("HanziTraining", "Could not change card schedule", error)
                advanceError = "Не удалось изменить расписание карточки. Попробуйте ещё раз."
            } finally {
                isAdvancing = false
            }
        }
    }
    LaunchedEffect(currentId) { scrollState.scrollTo(0) }
    LaunchedEffect(currentId, type, question.phrase?.id) {
        if (type.isContextExercise()) question.phrase?.id?.let { phraseId ->
            withContext(Dispatchers.IO) { db.recordPhrasePresentation(phraseId) }
        }
    }
    LaunchedEffect(currentId, type, attemptRevision, question.writingPromptSource, soundEnabled, textToSpeech) {
        if (selected == null && type.hasSpokenPrompt(question.writingPromptSource) && soundEnabled && textToSpeech != null) pronounce(question.card.hanzi)
    }
    LaunchedEffect(currentId, selected, soundEnabled, textToSpeech) {
        if (selected != null && !type.isAssemblyExercise() && type != ExerciseType.SENTENCE_STEPS && soundEnabled && textToSpeech != null) {
            pronounce(question.card.hanzi)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(20.dp).testTag("training.card.${currentCard.id}")) {
        Column(Modifier.fillMaxSize()) {
        val headerAnswer=selected?.takeUnless { type == ExerciseType.SENTENCE_STEPS }?.let { HeaderAnswer(question,it,
            if (type == ExerciseType.WRITE_HANZI) writingCorrectCredit else 1,
            phraseOnly=isPhraseTraining,voluntary=voluntaryReview) }
        val sequentialTarget = question.sequentialSteps.getOrNull(sequentialNavigation.index.intValue)?.target
        val sequentialComplete = type == ExerciseType.SENTENCE_STEPS && selected != null
        val statusPanel=if (type == ExerciseType.SENTENCE_STEPS && sequentialComplete) {
            val events = sequentialNavigation.balanceEvents
            val balance = events.sumOf { it.change }
            fun signed(value: Int) = if (value >= 0) "+$value" else value.toString()
            val words = question.sequentialSteps.flatMap { it.options + it.target }.associateBy { it.id }
            ProgressPanel(signed(balance), tr("Баланс сборки фразы", "Phrase assembly balance"), buildString {
                appendLine(tr("Баланс: ${signed(balance)}", "Balance: ${signed(balance)}"))
                appendLine(tr("Правильных ответов: ${events.count { it.correct }}", "Correct answers: ${events.count { it.correct }}"))
                appendLine(tr("Ошибок: ${events.count { !it.correct }}", "Errors: ${events.count { !it.correct }}"))
                appendLine(tr("Правильный ответ: +1. При ошибке вычитаются счётчики обеих карточек до обнуления.",
                    "A correct answer adds 1. An error subtracts both cards' counters before reset."))
                events.forEach { event ->
                    val target = words[event.left]?.hanzi.orEmpty()
                    val choice = words[event.right]?.hanzi.orEmpty()
                    if (event.correct) appendLine("✓ $target: +1")
                    else appendLine("✗ $target → $choice: ${signed(event.change)} (${signed(-event.leftLost)}, ${signed(-event.rightLost)})")
                }
            })
        } else if (type == ExerciseType.SENTENCE_STEPS && sequentialTarget != null)
            rememberCardProgressPanel(db,question.copy(card = sequentialTarget),
                listOf(attemptRevision,contentRevision,states[sequentialTarget.id]),schedulerConfig,clock.nowMillis())
        else if(isPhraseTraining && question.phrase!=null)
            rememberPhraseStatusPanel(db,question,listOf(attemptRevision,contentRevision),headerAnswer)
        else rememberCardProgressPanel(db,question,listOf(attemptRevision,contentRevision,states[currentId]),schedulerConfig,clock.nowMillis(),headerAnswer)
        ExerciseHeader(onBack,ExercisePanels(statusPanel,seriesProgress(headerAnswer)),modifier=Modifier.testTag("training.header")) {
            if (selected != null) ExerciseCommentButton(aiTemplates,
                answerContext={ ru.kuzmin.hanzi.training.aiAnswerContext(question,selected,orderedTokens,writingCorrectCredit) }) {
                val phrase = question.phrase?.let { original -> db.getPhrases(original.setId, "ru").firstOrNull { it.id == original.id } ?: original }
                ru.kuzmin.hanzi.training.aiExerciseExpressions(question.copy(
                    phrase = phrase), db.getCardsByIds(ru.kuzmin.hanzi.training.aiExerciseWordCards(question).map { it.id }))
            }
            Button(
                onClick = {
                    soundEnabled = if (soundEnabled) false else textToSpeech != null
                    if (!soundEnabled && selected == null && type.isAudioExercise()) {
                        type = trainingExerciseType(currentCard, cards, type, audioExercisesEnabled = false, writableHanzi = writingCharacters.keys)
                    }
                },
                modifier = Modifier.size(34.dp),
                enabled = textToSpeech != null,
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (soundEnabled) Color(0xFF4C9EEB) else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (soundEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) { Text(if (soundEnabled) "🔊" else "🔇", fontSize = 14.sp) }
            Box {
                Button(
                    onClick = {
                        showCardManagement = !showCardManagement
                        showTrainingInfo = false
                    },
                    modifier = Modifier.size(34.dp).testTag("training.manage"),
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4C9EEB), contentColor = Color.White),
                ) { Text("⚙", fontSize = 16.sp) }
                DropdownMenu(expanded = showCardManagement, onDismissRequest = { showCardManagement = false }) {
                    if (!isPhraseTraining && question.phrase == null && queueContext?.invoke()?.phraseMode != true) {
                        DropdownMenuItem(
                            text = { Text(tr("Показать очередь", "Show queue")) },
                            modifier = Modifier.testTag("training.showQueue"), enabled = !isAdvancing,
                            onClick = {
                                showCardManagement = false
                                val context = queueContext?.invoke() ?: ru.kuzmin.hanzi.training.TrainingQueueContext(
                                    activeIds, round, localTrainingSetName)
                                queuePreviewContext = if (isWordDrill) context.copy(
                                    stackIds = (context.stackIds + round).distinct(),
                                    roundIds = (round + context.roundIds).distinct()) else context
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(tr("Редактировать", "Edit")) },
                        modifier = Modifier.testTag("training.edit"),
                        enabled = !isAdvancing,
                        onClick = {
                            showCardManagement = false
                            trainingEditError = null
                            retainedQuestion = question
                            if (question.phrase != null) editingTrainingPhrase = feedbackPhrase
                            else editingTrainingCard = db.getCardsByIds(listOf(currentCard.id)).single()
                        },
                    )
                    DropdownMenuItem(text = { Text(tr("Импорт списка", "Import list")) },
                        modifier = Modifier.testTag("training.importList"), enabled = !isAdvancing,
                        onClick = {
                            retainedQuestion = question
                            showCardManagement = false
                            trainingEditError = null
                            trainingImportSetId = localTrainingSetId ?: learningUserSetId ?: question.phrase?.setId
                                ?: db.getSets().first { currentCard.id in db.getSetCardIds(it.id) }.id
                        })
                    if (!isPhraseTraining && !voluntaryReview) {
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tr("Перенос карточки обратно в словарь", "Return card to dictionary"))
                                Text(tr("Будет взята последней среди новых карточек.", "It will be served last among new cards."), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = { manageCurrentCard(CardManagementAction.RETURN_TO_DICTIONARY) },
                    )
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tr("Освоена, проверить через неделю", "Mastered, review in a week"))
                                Text(tr("Вернётся на повторение через 8 дней.", "It will return for review in 8 days."), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = { manageCurrentCard(CardManagementAction.REVIEW_IN_EIGHT_DAYS) },
                    )
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tr("Освоена, проверить через месяц", "Mastered, review in a month"))
                                Text(tr("Вернётся на повторение через 32 дня.", "It will return for review in 32 days."), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = { manageCurrentCard(CardManagementAction.REVIEW_IN_THIRTY_TWO_DAYS) },
                    )
                    }
                }
            }
            if (!isPhraseTraining) Button(
                onClick = { showTrainingInfo = true; showCardManagement = false },
                modifier = Modifier.size(34.dp),
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4C9EEB), contentColor = Color.White),
            ) { Text("i", fontWeight = FontWeight.Bold) }
        }
        if (type == ExerciseType.SENTENCE_STEPS) {
            SequentialPhraseContent(question, { if (soundEnabled) pronounce(it) }, onAttempt = { target, choice ->
                retainedQuestion = question
                val (changed, balanceEvent) = withContext(Dispatchers.IO) {
                    db.withAnswerTransaction {
                        val now = clock.nowMillis()
                        val before = db.getScheduledCardsByIds(listOf(target.id, choice.id).distinct())
                        val counts = matchingCycleCorrectCounts(before, schedulerConfig.correctAnswersPerCycle,
                            now, schedulerConfig.reviewStartingCorrectAnswers)
                        val event = ru.kuzmin.hanzi.training.sequentialPhraseBalanceEvent(target.id, choice.id, counts)
                        val updated = db.recordWordMatchingPair(target.id, choice.id, scheduler, now,
                            allowLearned = true, exerciseType = ExerciseType.SENTENCE_STEPS)
                        if (target.id != choice.id) {
                            var failures = db.loadDeferredDrillQueue()
                            listOf(target.id, choice.id).distinct().forEach { id ->
                                failures = if (isPhraseTraining)
                                    failures.recordFailure(ru.kuzmin.hanzi.training.DeferredDrillItem(id, ExerciseType.HANZI_TO_TRANSLATION))
                                else failures.recordOrdinaryMatchingFailure(id)
                            }
                            db.saveDeferredDrillQueue(failures)
                        }
                        updated to event
                    }
                }
                sequentialNavigation.balanceEvents.add(balanceEvent)
                if (target.id != choice.id) sequentialHadErrors = true
                states = states + changed.associateBy { it.cardId }
                changed.forEach { reviewHistoryCache.remove(it.cardId) }
                true
            }, onFinished = { retainedQuestion = question; selected = question.correctAnswer },
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("training.content"),
                navigation = sequentialNavigation)
        } else if (fixedWordChoices) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val contentHeight = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(scrollState).testTag("training.content")) {
                FixedWordChoiceBody(question, selected, feedbackCard, wordFont, handwrittenWord,
                    soundEnabled && textToSpeech != null,
                    onAnswer = { answer -> if (selected == null) { retainedQuestion = question; selected = answer } },
                    pronounce = ::pronounce, modifier = Modifier.fillMaxWidth().height(contentHeight))
            }
        } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState).testTag("training.content"),
            horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Text(
            if (type == ExerciseType.WRITE_HANZI) {
                if (question.writingCharacterTotal > 1) {
                    val maskedWord = question.card.hanzi.mapIndexed { index, character ->
                        if (index == question.writingCharacterIndex) "＿" else character.toString()
                    }.joinToString("")
                    tr("Дополните слово: $maskedWord", "Complete the word: $maskedWord")
                } else tr("Напишите иероглиф", "Write the character")
            } else type.prompt,
            style = MaterialTheme.typography.titleMedium,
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
                OutlinedButton(onClick = { pronounce(question.card.hanzi) }, enabled = soundEnabled && textToSpeech != null) {
                    Text(tr("🔊 Прослушать ещё раз", "🔊 Listen again"))
                }
            }
        } else {
            if (!type.isAssemblyExercise() && question.phrase?.content?.contains(question.correctAnswer) == false) {
                Text(question.phrase.content, fontSize = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Text(
                displayHanzi(question.question),
                fontSize = if (question.phrase != null) 22.sp else if (type.hanziIsQuestion()) 76.sp else 34.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("training.question").semantics { handwrittenHanziStyle = handwrittenWord },
                fontFamily = wordFont,
            )
            if (type.isSpokenPinyinPrompt() && soundEnabled && textToSpeech != null) {
                OutlinedButton(onClick = { pronounce(question.card.hanzi) }, modifier = Modifier.testTag("training.prompt.replay")) {
                    Text(tr("🔊 Прослушать ещё раз", "🔊 Listen again"))
                }
            }
            if (type == ExerciseType.SENTENCE_TRANSLATION) OutlinedButton(
                onClick = { pronounce(question.phrase?.content.orEmpty()) }, enabled = soundEnabled && textToSpeech != null,
            ) { Text(tr("🔊 Прослушать фразу", "🔊 Listen to sentence")) }
        }
        if (selected != null) {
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
                            OutlinedButton(onClick = { pronounce(phrase.content) }, enabled = soundEnabled && textToSpeech != null) {
                                Text(tr("🔊 Повторить предложение", "🔊 Repeat sentence"))
                            }
                        }
                        Text(phrase.content)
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
            question.writingHanzi?.let(writingCharacters::get)?.let { writingCharacter -> key(currentId, type) {
                WritingAnswerField(
                    character = writingCharacter,
                    requiredTailStrokes = question.writingRequiredTailStrokes,
                    modifier = Modifier.fillMaxWidth(),
                    onHint = { rememberDrillFailure() },
                    onCompleted = { credit ->
                        retainedQuestion = question
                        writingCorrectCredit = credit
                        selected = if (credit > 0) question.correctAnswer else "__writing_failed__"
                    },
                )
            } }
        } else if (type.isAssemblyExercise() && question.sentenceOrderTask != null) {
            SentenceAssemblyContent(question,sentenceSlots,selected,{ sentenceSlots=it }) {
                if(soundEnabled) pronounce(it)
            }
        } else question.options.forEachIndexed { index, answer ->
            val color = when {
                selected == null -> MaterialTheme.colorScheme.surfaceVariant
                answer == question.correctAnswer -> Color(0xFFB9E7C3)
                answer == selected -> Color(0xFFFFC1C1)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            ElevatedButton(
                onClick = { if (selected == null) { retainedQuestion = question; selected = answer } },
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
        if (fixedWordChoices || type == ExerciseType.SENTENCE_STEPS || selected != null || isAdvancing || advanceError != null) Box(
            Modifier.fillMaxWidth().then(if (fixedWordChoices || type == ExerciseType.SENTENCE_STEPS) Modifier.height(32.dp) else Modifier.heightIn(min = 32.dp)).testTag("training.result"),
            contentAlignment = Alignment.Center,
        ) {
            if (isAdvancing) Text(
                "Подготавливаем следующую карточку…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            ) else if (advanceError != null) Text(
                advanceError!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            ) else if (selected != null) Text(
                when {
                    type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1 -> tr("По образцу — −1 к серии", "Traced — streak reduced by 1")
                    isCorrect -> tr("Верно", "Correct")
                    else -> tr("Не верно", "Incorrect")
                },
                color = if (isCorrect) Color(0xFF18733B) else if (type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
        }
        if (type.isAssemblyExercise() && question.sentenceOrderTask != null && selected == null) {
            Row(Modifier.fillMaxWidth().testTag("training.footer"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { sentenceSlots = sentenceSlots.undo() },
                    enabled = orderedTokens.isNotEmpty(), modifier = Modifier.weight(1f).testTag("training.order.undo")) {
                    Text(tr("Убрать последнее", "Undo last"))
                }
                Button(onClick = {
                    val task = checkNotNull(question.sentenceOrderTask)
                    val correct = if (type == ExerciseType.SENTENCE_TRANSLATION) translationAnswerIsCorrect(task, orderedTokens) else task.isCorrect(orderedTokens)
                    retainedQuestion = question
                    selected = if (correct) question.correctAnswer else "__sentence_order_failed__"
                }, enabled = orderedTokens.size == question.orderingAnswerSize,
                    modifier = Modifier.weight(1f).testTag("training.order.check")) { Text(tr("Проверить", "Check")) }
            }
        }
        if (selected != null) Button(
            onClick = {
                if (isAdvancing) return@Button
                val ok = selected == question.correctAnswer
                val correctCredit = if (type == ExerciseType.WRITE_HANZI && ok) writingCorrectCredit else 1
                val neutralWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1
                val skippedWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -2
                val requiresImmediateRetry = isWordDrill && !ok && !neutralWriting && !skippedWriting
                val now = clock.nowMillis()
                val stateBeforeAnswer = states
                val activeIdsBeforeAnswer = activeIds
                val roundBeforeAnswer = round
                val streakBeforeAnswer = correctStreak
                val typeBeforeAnswer = type
                val sequentialErrorsBeforeAnswer = sequentialHadErrors
                val nextSentenceRetryPhraseId = if (!ok && (isPhraseTraining || requiresImmediateRetry) &&
                    typeBeforeAnswer.isAssemblyExercise()) question.phrase?.id else null
                val correctionAttempt = question.phrase?.id != null && sentenceRetryPhraseId == question.phrase.id
                val deferredBeforeAnswer = deferredFailedExercises
                val audioExercisesEnabled = soundEnabled && textToSpeech != null
                val answeredCard = question.card
                isAdvancing = true
                advanceError = null
                scope.launch {
                    try {
                        val advance = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                            if (isWordDrill) {
                                val queue = db.loadDeferredDrillQueue()
                                if (queue.seriesIds != null) {
                                    db.saveDeferredDrillQueue(queue.finishSeriesAnswer(answeredCard.id, typeBeforeAnswer,
                                        ok && !neutralWriting && !skippedWriting))
                                } else if (!ok || neutralWriting || skippedWriting) {
                                    val failure = ru.kuzmin.hanzi.training.DeferredDrillItem(answeredCard.id, typeBeforeAnswer)
                                    db.saveDeferredDrillQueue(queue.recordFailure(failure))
                                }
                            }
                            val confused = if (ok) null else question.optionCards[selected]?.takeIf { it.id != answeredCard.id }
                                ?.let { db.recordConfusedChoice(it.id, schedulerConfig, now) }
                            confused?.let { reviewHistoryCache.remove(it.cardId) }
                            val statesWithConfusion = if (confused == null) stateBeforeAnswer else stateBeforeAnswer + (confused.cardId to confused)
                            if (voluntaryReview) {
                                val reviewed = db.recordVoluntaryReviewAnswer(answeredCard.id, ok, typeBeforeAnswer, scheduler)
                                reviewHistoryCache.remove(answeredCard.id)
                                val remaining = roundBeforeAnswer.drop(1)
                                val available = db.getScheduledCardsByIds(remaining)
                                    .filter { it.isAvailableForVoluntaryReview(now) }.mapTo(hashSetOf()) { it.cardId }
                                val next = remaining.filter { it in available }
                                val nextCard = next.firstOrNull()?.let { id -> cards.find { it.id == id } }
                                return@withAnswerTransaction TrainingAdvance(statesWithConfusion + (reviewed.cardId to reviewed), next, next,
                                    trainingExerciseType(nextCard, cards, typeBeforeAnswer, audioExercisesEnabled),
                                    if (ok) streakBeforeAnswer + 1 else 0, emptyMap())
                            }
                            var skippedPhraseWordIds = emptyList<Long>()
                            var requiredPhraseWordIds = emptyList<Long>()
                            fun preparePhraseMatching(): List<HanziCard> {
                                val translationError = typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION && !ok
                                if (typeBeforeAnswer == ExerciseType.SENTENCE_STEPS) {
                                    val words = question.sequentialSteps.flatMap { it.options }.distinctBy { it.id }
                                    val required = phraseMatchingRequiredCards(words, db.getLearnedWordIdsForPhraseMatching(words.map { it.id }))
                                    requiredPhraseWordIds = required.map { it.id }
                                    skippedPhraseWordIds = words.map { it.id } - requiredPhraseWordIds.toSet()
                                    if (required.isEmpty()) return emptyList()
                                    return balancedPhraseMatchingCards(required, unusedPhraseMatchingFillers(
                                        loadPhraseMatchingFillers(words.map { it.id }, activeIdsBeforeAnswer, planning = true), words))
                                }
                                if (question.phrase == null || (!translationError &&
                                    (!matchWordsAfterPhrase || typeBeforeAnswer != ExerciseType.SENTENCE_ORDER || !shouldMatchAfterSentence(ok, correctionAttempt)))) return emptyList()
                                val task = checkNotNull(question.sentenceOrderTask)
                                val matchingWords = if (translationError) phraseWords(question.phrase, knownPhraseCards).orEmpty()
                                    else task.words + question.orderingTokens.map { it.substringAfter('|') }
                                val words = db.getPhraseMatchingCards(question.phrase, matchingWords, firstHskLevel, activeIdsBeforeAnswer.toSet(), languageCode)
                                val required = phraseMatchingRequiredCards(words, db.getLearnedWordIdsForPhraseMatching(words.map { it.id }))
                                requiredPhraseWordIds = required.map { it.id }
                                skippedPhraseWordIds = (words.map { it.id } - required.map { it.id }.toSet())
                                if (required.isEmpty()) return emptyList()
                                return balancedPhraseMatchingCards(required, unusedPhraseMatchingFillers(
                                    loadPhraseMatchingFillers(words.map { it.id }, activeIdsBeforeAnswer, planning = true), words))
                            }
                            val creditedPhraseCardIds = question.phrase?.let { phrase ->
                                if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) {
                                    db.getSentenceOrderCreditedCardIds(phrase.id, checkNotNull(question.sentenceOrderTask).missingWords)
                                } else phrase.linkedCardIds.distinct()
                            }.orEmpty()
                            val phraseModeAnswer = isPhraseTraining && question.phrase != null
                            val sharedContextPhraseCredit = !phraseModeAnswer && ok && typeBeforeAnswer != ExerciseType.SENTENCE_STEPS &&
                                typeBeforeAnswer.isContextExercise() && question.phrase != null
                            if (phraseModeAnswer) {
                                val phrase = checkNotNull(question.phrase)
                                val phraseId = phrase.id
                                val attemptKey = "phrase-" + java.util.UUID.randomUUID().toString()
                                val phraseCorrect = ok && (typeBeforeAnswer != ExerciseType.SENTENCE_STEPS || !sequentialErrorsBeforeAnswer)
                                db.recordPhraseTrainingAttempt(checkNotNull(localTrainingSetId), phraseCorrect, attemptKey)
                                if (!correctionAttempt) db.recordPhraseAnswer(phraseId, phraseCorrect)
                                if (typeBeforeAnswer == ExerciseType.SENTENCE_STEPS) {
                                    val nextQueue = advancePhraseQueue(phraseQueue, true, stateBeforeAnswer)
                                    val postPhraseCards = preparePhraseMatching()
                                    return@withAnswerTransaction TrainingAdvance(stateBeforeAnswer, activeIdsBeforeAnswer,
                                        nextQueue.map { it.cardId },
                                        ExerciseType.SENTENCE_ORDER,
                                        streakBeforeAnswer, deferredBeforeAnswer, phraseQueue = nextQueue,
                                        phraseMatchingCards = postPhraseCards, phraseMatchingSkippedIds = skippedPhraseWordIds,
                                        phraseMatchingRequiredIds = requiredPhraseWordIds)
                                }
                                if (!correctionAttempt) db.recordSentenceOrderAnswer(phraseId, ok, checkNotNull(question.sentenceOrderTask).isFullAssembly,
                                    question.sentenceOrderTask.words.size, question.sentenceOrderTask.difficultyLevel)
                                // Only hidden words are evidence in a template exercise.
                                // An error in a dedicated phrase session resets only the phrase
                                // streak: it must not penalise any word card.
                                val updatedStates = if (ok && !correctionAttempt) {
                                    val linkedCardIds = creditedPhraseCardIds
                                    val storedStates = db.getScheduledCardsByIds(linkedCardIds).associateBy { it.cardId }
                                    val updatedCards = linkedCardIds.mapNotNull { cardId ->
                                        val previous = stateBeforeAnswer[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        when {
                                            previous.status == CardStatus.MASTERED -> previous
                                            previous.status == CardStatus.REVIEW_WAITING && previous.nextReviewAt > now -> previous
                                            else -> scheduler.answer(scheduler.beginCycle(db.prepareConsolidation(previous)), true, now)
                                        }
                                    }
                                    db.saveScheduledCards(updatedCards)
                                    linkedCardIds.forEach { cardId ->
                                        db.recordAnswer(cardId, true, correctCredit, typeBeforeAnswer.name, attemptKey)
                                    }
                                    stateBeforeAnswer + updatedCards.associateBy { it.cardId }
                                } else stateBeforeAnswer
                                val refilledStates = refillAfterAnswer(stateBeforeAnswer, updatedStates)
                                val nextQueue = advancePhraseQueue(phraseQueue, ok, refilledStates)
                                val postPhraseCards = preparePhraseMatching()
                                return@withAnswerTransaction TrainingAdvance(
                                    states = refilledStates,
                                    activeIds = activeIdsBeforeAnswer,
                                    round = nextQueue.map { it.cardId },
                                    exerciseType = if (ok && !correctionAttempt) ExerciseType.SENTENCE_STEPS else ExerciseType.SENTENCE_ORDER,
                                    correctStreak = streakBeforeAnswer,
                                    deferredFailedExercises = deferredBeforeAnswer,
                                    phraseQueue = nextQueue,
                                    phraseMatchingCards = postPhraseCards,
                                    phraseMatchingSkippedIds = skippedPhraseWordIds,
                                    phraseMatchingRequiredIds = requiredPhraseWordIds,
                                )
                            }
                            // Persist task-specific progress before testing completion gates.
                            if(typeBeforeAnswer == ExerciseType.WRITE_HANZI) question.writingHanzi?.let { written ->
                                writingCharacters[written]?.let { db.recordWritingResult(answeredCard.id,written,it.strokes.size,ok && !neutralWriting && !skippedWriting) }
                            }
                            if(typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) question.phrase?.let { phrase ->
                                val task = checkNotNull(question.sentenceOrderTask)
                                db.recordSentenceOrderAnswer(phrase.id,ok,task.isFullAssembly,task.words.size,task.difficultyLevel)
                            }
                            var sharedContextUpdatedCards = emptyList<ru.kuzmin.hanzi.training.ScheduledCard>()
                            var sharedContextCreditedCardIds = emptyList<Long>()
                            val updated = when {
                                typeBeforeAnswer == ExerciseType.SENTENCE_STEPS -> stateBeforeAnswer.getValue(answeredCard.id)
                                typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION && !ok -> stateBeforeAnswer.getValue(answeredCard.id).copy(reviewFirstPending = false)
                                neutralWriting -> ru.kuzmin.hanzi.training.writingHintResult(stateBeforeAnswer.getValue(answeredCard.id))
                                isWordDrill && stateBeforeAnswer.getValue(answeredCard.id).status != CardStatus.LEARNING ->
                                    scheduler.answerPhraseMatching(stateBeforeAnswer.getValue(answeredCard.id), ok, now)
                                sharedContextPhraseCredit -> {
                                    sharedContextCreditedCardIds = creditedPhraseCardIds
                                    val storedStates = db.getScheduledCardsByIds(sharedContextCreditedCardIds).associateBy { it.cardId }
                                    // Credit other words first so completion sees their new learned states.
                                    sharedContextUpdatedCards = sharedContextCreditedCardIds.sortedBy { it == answeredCard.id }.mapNotNull { cardId ->
                                        val previous = stateBeforeAnswer[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        val prepared = db.prepareConsolidation(previous)
                                        val credited = if (typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION) scheduler.answerPhraseMatching(prepared, true, now)
                                        else scheduler.answerSharedPhraseWord(prepared, now) { active ->
                                            if (cardId == answeredCard.id) db.answerIndividual(scheduler,active,true,now,typeBeforeAnswer)
                                            else scheduler.answer(active, true, now)
                                        }
                                        val result = if (cardId == answeredCard.id) credited.copy(reviewFirstPending = false) else credited
                                        db.saveScheduledCards(listOf(result))
                                        result
                                    }
                                    sharedContextUpdatedCards.firstOrNull { it.cardId == answeredCard.id }
                                        ?: stateBeforeAnswer.getValue(answeredCard.id)
                                }
                                else -> db.answerIndividual(scheduler,stateBeforeAnswer.getValue(answeredCard.id), ok, now, typeBeforeAnswer,correctCredit).copy(reviewFirstPending = false)
                            }
                            var nextStates = if (sharedContextPhraseCredit) {
                                statesWithConfusion + sharedContextUpdatedCards.associateBy { it.cardId }
                            } else statesWithConfusion + (updated.cardId to updated)
                            db.saveScheduledCards(
                                when {
                                    sharedContextPhraseCredit -> emptyList()
                                    else -> listOf(updated)
                                },
                            )
                            if (!neutralWriting && typeBeforeAnswer != ExerciseType.SENTENCE_STEPS) {
                                if (sharedContextPhraseCredit) {
                                    val attemptKey = "context-" + java.util.UUID.randomUUID().toString() +
                                        "-anchor-" + rotationAnchorKey(answeredCard)
                                    sharedContextCreditedCardIds.sortedBy { it != answeredCard.id }.forEach { cardId ->
                                        db.recordAnswer(cardId, true, correctCredit, typeBeforeAnswer.name, attemptKey)
                                    }
                                } else db.recordAnswer(answeredCard.id, ok, correctCredit, typeBeforeAnswer.name)
                                (sharedContextCreditedCardIds + answeredCard.id).forEach { reviewHistoryCache.remove(it) }
                                if (typeBeforeAnswer.isContextExercise()) question.phrase?.id?.let { phraseId ->
                                    if (typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION) {
                                        val successAt = db.recordSentenceTranslationAnswer(phraseId, ok)
                                        if (ok) {
                                            val key = phraseContentKey(checkNotNull(question.phrase).content)
                                            translationSuccessTimes[key] = maxOf(translationSuccessTimes[key] ?: 0L, successAt)
                                        }
                                    } else db.recordPhraseAnswer(phraseId, ok)
                                }
                            }
                            if (typeBeforeAnswer == ExerciseType.SENTENCE_STEPS) question.phrase?.let { db.recordPhraseAnswer(it.id, !sequentialErrorsBeforeAnswer) }
                            // Tracing loses one cycle credit without recording an error,
                            // and makes the next writing task easier by one missing stroke.

                            nextStates = refillAfterAnswer(stateBeforeAnswer, nextStates)
                            if (!isWordDrill && !isPhraseTraining && !voluntaryReview) {
                                val queue = db.loadDeferredDrillQueue()
                                if (queue.ordinary.isNotEmpty()) {
                                    val retryStates = db.getScheduledCardsByIds(queue.ordinary.map { it.cardId })
                                    val learned = learnedMatchingWordIds(retryStates, now)
                                    val next = if (typeBeforeAnswer == ExerciseType.SENTENCE_STEPS)
                                        queue.copy(ordinary = queue.ordinary.filterNot { it.cardId in learned })
                                    else queue.afterOrdinaryAnswer(answeredCard.id, typeBeforeAnswer,
                                        ok && !neutralWriting && !skippedWriting, learned, allowEarly = activeIdsBeforeAnswer.size == 1)
                                    db.saveDeferredDrillQueue(next)
                                }
                            }
                            val postPhraseCards = preparePhraseMatching()
                            // Dedicated phrase sessions returned above with their own queue.
                            val sharedActiveCardFinished = sharedContextPhraseCredit &&
                                sharedContextUpdatedCards.any { it.cardId in activeIdsBeforeAnswer && it.status != CardStatus.LEARNING }
                            val nextActiveIds = if (isWordDrill) {
                                db.loadDeferredDrillQueue().seriesIds.orEmpty().distinct()
                            } else if (updated.status != CardStatus.LEARNING || sharedActiveCardFinished ||
                                db.loadDeferredDrillQueue().ordinary.any { it.remainingAnswers == 0 } ||
                                typeBeforeAnswer == ExerciseType.SENTENCE_STEPS && activeIdsBeforeAnswer.any { statesWithConfusion[it]?.status != CardStatus.LEARNING }) {
                                val stack = buildAllowedStack(nextStates.values, now)
                                nextStates = nextStates + stack.associateBy { it.cardId }
                                db.saveScheduledCards(stack)
                                stack.map { it.cardId }
                            } else {
                                activeIdsBeforeAnswer
                            }

                            val remaining = roundBeforeAnswer.drop(1).filter { it in nextActiveIds }
                            val nextCards = loadQueueCards(nextActiveIds)
                            val baseNextRound = if (isWordDrill) db.loadDeferredDrillQueue().seriesIds ?: roundBeforeAnswer.drop(1) else if (requiresImmediateRetry) {
                                listOf(answeredCard.id) + remaining
                            } else if (remaining.isNotEmpty()) {
                                remaining
                            } else {
                                scheduler.nextRound(nextActiveIds, answeredCard.id, Random(System.nanoTime()))
                            }
                            // A wrong answer deliberately repeats the same phrase immediately.
                            val readyRetry = if (!isWordDrill && !isPhraseTraining && !voluntaryReview)
                                db.loadDeferredDrillQueue().ordinary.firstOrNull { it.cardId in nextActiveIds &&
                                    (it.remainingAnswers == 0 || nextActiveIds.size == 1) }?.cardId else null
                            val nextRound = if (readyRetry != null && !requiresImmediateRetry)
                                listOf(readyRetry) + baseNextRound.filterNot { it == readyRetry } else baseNextRound
                            val nextStreak = if (neutralWriting) streakBeforeAnswer else if (ok) streakBeforeAnswer + correctCredit else 0
                            val nextCard = nextRound.firstOrNull()?.let { id -> nextCards.firstOrNull { it.id == id } }
                            val deferredAfterAnswer = deferredBeforeAnswer.toMutableMap()
                            if (ok && typeBeforeAnswer.isAssemblyExercise()) deferredAfterAnswer.remove(answeredCard.id)
                            if (!isWordDrill && requiresImmediateRetry) deferredAfterAnswer[answeredCard.id] = typeBeforeAnswer
                            nextCard?.let { deferredAfterAnswer.remove(it.id) }
                            val nextVocabulary = wordVocabulary(nextActiveIds,nextStates)
                            val availableContext = availableContextExercises(nextCard, contextPhrasePool, nextVocabulary)
                            val nextRepeat = if (isWordDrill) db.loadDeferredDrillQueue().active.firstOrNull()
                                ?.takeIf { it.cardId == nextCard?.id }?.exerciseType else null
                            val nextType = if (nextRepeat != null) nextRepeat else if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (requiresImmediateRetry && typeBeforeAnswer.isAssemblyExercise()) typeBeforeAnswer else if (readyRetry != null && readyRetry == nextCard?.id) ExerciseType.HANZI_TO_TRANSLATION else if (contextExercisePreview) {
                                nextContextExerciseType(typeBeforeAnswer, nextCard, phrasePoolFor(nextCard, contextPhrasePool), nextVocabulary)
                                    ?: trainingExerciseType(nextCard, nextCards, typeBeforeAnswer, audioExercisesEnabled, writingCharacters.keys, availableContext, nextStates)
                            } else {
                                trainingExerciseType(nextCard, nextCards, typeBeforeAnswer, audioExercisesEnabled, writingCharacters.keys, availableContext, nextStates)
                            }
                            if (!isLocalTraining) persistSession(TrainingSession(
                                if (postPhraseCards.isEmpty()) nextType else if (requiresImmediateRetry) typeBeforeAnswer else ExerciseType.WORD_MATCH, nextRound, nextStreak,
                                phraseMatchingQueue = postPhraseCards.takeIf { it.isNotEmpty() }?.let { planned -> PhraseMatchingQueue(planned.map { card -> card.id }, shownIds = skippedPhraseWordIds, requiredIds = requiredPhraseWordIds.filter { id -> planned.any { it.id == id } },sourceWords=question.sentenceOrderTask?.words?.toSet() ?: question.sequentialSteps.map { phraseMatchingWordKey(it.target) }.toSet()) },
                                sentenceRetryPhraseId = nextSentenceRetryPhraseId,
                                activeCardIds=nextActiveIds,
                            ))
                            TrainingAdvance(nextStates, nextActiveIds, nextRound, nextType, nextStreak, deferredAfterAnswer,
                                cards = nextCards, phraseMatchingCards = postPhraseCards, phraseMatchingSkippedIds = skippedPhraseWordIds,
                                phraseMatchingRequiredIds = requiredPhraseWordIds)
                        } }
                        advance.cards?.let { cards = it }
                        sentenceRetryPhraseId = nextSentenceRetryPhraseId
                        if (advance.phraseMatchingCards.isNotEmpty()) {
                            phraseMatchingCards = advance.phraseMatchingCards
                            phraseMatchingQueue = PhraseMatchingQueue(phraseMatchingCards.map { it.id }, shownIds = advance.phraseMatchingSkippedIds,
                                requiredIds = advance.phraseMatchingRequiredIds.filter { id -> phraseMatchingCards.any { it.id == id } },sourceWords=question.sentenceOrderTask?.words?.toSet() ?: question.sequentialSteps.map { phraseMatchingWordKey(it.target) }.toSet())
                            matchingBoard = null
                        }
                        if (ok && !neutralWriting) checkLocalWordsCompleted(stateBeforeAnswer, advance.states)
                        states = advance.states + db.getScheduledCardsByIds(advance.phraseMatchingCards.map { it.id }).associateBy { it.cardId }
                        activeIds = advance.activeIds
                        round = advance.round
                        type = advance.exerciseType
                        correctStreak = advance.correctStreak
                        deferredFailedExercises = advance.deferredFailedExercises
                        if (isWordDrill) onWordDrillProgress(advance.round)
                        advance.phraseQueue?.let { next ->
                            val entries = if (contentRevision > 0) availablePhraseEntries(sessionTrainingPhrases, sessionPhraseVocabulary, cards).associateBy { it.phraseId } else null
                            phraseQueue = if (entries == null) next else next.mapNotNull { entries[it.phraseId] }
                        }
                        refreshPhraseAvailability(stateBeforeAnswer, states)
                        if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) phraseOrderProgressRevision++
                        if (typeBeforeAnswer.isContextExercise()) phraseLearningProgressRevision++
                        attemptRevision++
                    } catch (error: Exception) {
                        Log.e("HanziTraining", "Could not advance training queue", error)
                        advanceError = "Не удалось подготовить следующую карточку. Попробуйте ещё раз."
                    } finally {
                        isAdvancing = false
                    }
                }
            },
            enabled = !isAdvancing && (type.isAssemblyExercise() || !(soundEnabled && audioPlaybackPending)),
            modifier = Modifier.fillMaxWidth().then(if (fixedWordChoices || type == ExerciseType.SENTENCE_STEPS) Modifier.height(48.dp) else Modifier).testTag("training.next"),
        ) { Text(if (isPhraseTraining || type == ExerciseType.SENTENCE_STEPS) tr("Далее", "Next") else "Следующая карточка") }
        else if (type == ExerciseType.SENTENCE_STEPS && sequentialNavigation.solved.value &&
            sequentialNavigation.index.intValue < question.sequentialSteps.lastIndex) {
            Button(onClick = sequentialNavigation::next,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sentence.steps.next")) {
                Text(tr("Далее", "Next"))
            }
        } else if (fixedWordChoices || type == ExerciseType.SENTENCE_STEPS) Spacer(Modifier.height(48.dp))
        }
    }
}

private fun formatReviewInterval(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "ещё не запускался"
    intervalMillis % (24L * 60 * 60 * 1000) == 0L -> "${intervalMillis / (24L * 60 * 60 * 1000)} дн."
    intervalMillis % (60L * 60 * 1000) == 0L -> "${intervalMillis / (60L * 60 * 1000)} ч"
    else -> "${intervalMillis / (60 * 1000)} мин."
}

private fun formatReviewIntervalEnglish(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "not started"
    intervalMillis < 60L * 60 * 1000 -> "${intervalMillis / (60 * 1000)} min"
    intervalMillis < 24L * 60 * 60 * 1000 -> "${intervalMillis / (60 * 60 * 1000)} h"
    else -> "${intervalMillis / (24 * 60 * 60 * 1000)} d"
}

internal fun makeQuestion(
    card: HanziCard,
    rotationCards: List<HanziCard>,
    sameSetCards: List<HanziCard>,
    allTrainingCards: List<HanziCard>,
    type: ExerciseType,
    writingAudioEnabled: Boolean = false,
    writableHanzi: Set<String> = emptySet(),
    phrasePool: List<DictionaryPhrase> = emptyList(),
    knownPhraseCards: PhraseVocabulary = PhraseVocabulary(),
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
    fallbackAnswerCards: () -> List<HanziCard> = { emptyList() },
    excludedDistractorHanzi: Set<String> = emptySet(),
    writingCharacterFor: (List<String>) -> String = { it.first() },
    preserveCandidateOrder: Boolean = false,
    writingRequiredTailFor: (String) -> Int = { 1 },
): TrainingQuestion {
    if (type.isContextExercise()) {
        if (contextExerciseAvailable(card, type, phrasePool, knownPhraseCards)) {
            return makeContextQuestion(card, type, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks)
        }
        // The selected type can become stale when a linked phrase is deleted,
        // filtered from "New phrases", or stops being readable. A normal
        // question is a safe fallback; the effect above stores its type.
        return makeQuestion(
            card, rotationCards, sameSetCards, allTrainingCards,
            ExerciseType.HANZI_TO_TRANSLATION, writingAudioEnabled,
            writableHanzi, phrasePool, knownPhraseCards,
            phrasePresentationCounts, phraseOrderStreaks, fallbackAnswerCards, excludedDistractorHanzi, writingCharacterFor,
            preserveCandidateOrder, writingRequiredTailFor,
        )
    }
    if (type == ExerciseType.HANZI_TO_TONES) {
        return TrainingQuestion(card, type, card.hanzi, card.pinyin, toneOptions(card.pinyin))
    }
    if (type == ExerciseType.WORD_ASSEMBLY) {
        val word = ru.kuzmin.hanzi.data.cardHanziKey(card.hanzi)
        if (!ru.kuzmin.hanzi.training.canAssembleWord(word)) return makeQuestion(card, rotationCards,
            sameSetCards, allTrainingCards, ExerciseType.HANZI_TO_TRANSLATION, fallbackAnswerCards = fallbackAnswerCards)
        val task = ru.kuzmin.hanzi.training.makeWordAssemblyTask(word,
            (rotationCards + sameSetCards + allTrainingCards).map { it.hanzi })
        return TrainingQuestion(card, type, ru.kuzmin.hanzi.training.translationSense(card.translation), word, emptyList(),
            orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
    }
    if (type == ExerciseType.WRITE_HANZI) {
        val characters: List<String> = card.hanzi.map(Char::toString).filter(writableHanzi::contains)
        val writingHanzi = writingCharacterFor(characters)
        val writingIndex = card.hanzi.indexOf(writingHanzi)
        val source = buildList {
            add(WritingPromptSource.PINYIN)
            add(WritingPromptSource.TRANSLATION)
            if (writingAudioEnabled) add(WritingPromptSource.AUDIO)
        }.random()
        val question = when (source) {
            WritingPromptSource.PINYIN -> card.pinyin
            WritingPromptSource.TRANSLATION -> ru.kuzmin.hanzi.training.translationSense(card.translation)
            WritingPromptSource.AUDIO -> ""
        }
        return TrainingQuestion(
            card, type, question, card.hanzi, emptyList(), source,
            writingHanzi = writingHanzi,
            writingCharacterIndex = writingIndex,
            writingCharacterTotal = hanziCharacterCount(card.hanzi),
            writingRequiredTailStrokes = writingRequiredTailFor(writingHanzi),
        )
    }
    val senseById = mutableMapOf<Long, String>()
    fun sense(current: HanziCard) = senseById.getOrPut(current.id) { ru.kuzmin.hanzi.training.translationSense(current.translation) }
    val answer: (HanziCard) -> String = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.HANZI_TO_PINYIN -> { current -> current.pinyin }
        ExerciseType.HANZI_TO_TONES -> { current -> current.pinyin }
        ExerciseType.TRANSLATION_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.TRANSLATION_TO_PINYIN -> { current -> current.pinyin }
        ExerciseType.AUDIO_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.AUDIO_TO_TRANSLATION -> { current -> sense(current) }
        ExerciseType.WRITE_HANZI -> { current -> current.hanzi }
        ExerciseType.WORD_MATCH -> { current -> current.translation }
        ExerciseType.WORD_PINYIN_MATCH -> { current -> current.pinyin }
        ExerciseType.WORD_ASSEMBLY -> { current -> current.hanzi }
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR, ExerciseType.SENTENCE_STEPS -> { current -> current.translation }
    }
    val correct = answer(card)
    val distractors = ru.kuzmin.hanzi.training.selectWordAnswerCards(card, type, answer,
        rotationCards, sameSetCards, allTrainingCards, fallbackAnswerCards, excludedDistractorHanzi,
        preserveCandidateOrder = preserveCandidateOrder)
    val optionCards = (listOf(card) + distractors).associateBy(answer)
    val options = completeWordAnswerOptions(correct, distractors.map(answer)) { emptySequence() }
    val question = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES -> card.hanzi
        ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN -> sense(card)
        ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> card.pinyin
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION -> ""
        ExerciseType.WRITE_HANZI -> ""
        ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH -> ""
        ExerciseType.WORD_ASSEMBLY -> card.translation
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR, ExerciseType.SENTENCE_STEPS -> ""
    }
    return TrainingQuestion(card, type, question, correct, options, optionCards = options.associateWith { optionCards.getValue(it) })
}

private fun ExerciseType.isContextExercise() = this in contextExerciseTypes
private fun ExerciseType.isAssemblyExercise() = this == ExerciseType.SENTENCE_ORDER || this == ExerciseType.SENTENCE_TRANSLATION || this == ExerciseType.WORD_ASSEMBLY

private val contextExerciseTypes = listOf(
    ExerciseType.SENTENCE_GAP,
    ExerciseType.SENTENCE_ORDER,
    ExerciseType.SENTENCE_TRANSLATION,
    ExerciseType.SENTENCE_STEPS,
    ExerciseType.SENTENCE_MATCH,
    ExerciseType.MINI_TEXT,
    ExerciseType.COLLOCATION,
    ExerciseType.CONFUSABLE_WORDS,
    ExerciseType.SENTENCE_ERROR,
)

private fun nextContextExerciseType(
    previous: ExerciseType?,
    card: HanziCard?,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
): ExerciseType? {
    if (card == null) return null
    val firstIndex = previous?.let(contextExerciseTypes::indexOf)?.takeIf { it >= 0 }?.plus(1) ?: 0
    return (contextExerciseTypes.indices)
        .map { contextExerciseTypes[(firstIndex + it) % contextExerciseTypes.size] }
        .firstOrNull { contextExerciseAvailable(card, it, phrasePool, knownPhraseCards) }
}

private fun linkedPhrases(
    card: HanziCard,
    phrasePool: List<DictionaryPhrase>,
    exerciseType: ExerciseType? = null,
): List<DictionaryPhrase> = phrasePool.filter { phrase ->
    card.id in phrase.linkedCardIds && phrase.content.contains(card.hanzi.trim().replace(Regex("\\d+$"), "")) &&
        (exerciseType == null || exerciseType.isAssemblyExercise() || exerciseType == ExerciseType.SENTENCE_STEPS || (exerciseType in phrase.exerciseTypes &&
            (exerciseType in phrase.cardExerciseData[phraseExerciseCardKey(card)].orEmpty() || exerciseType in phrase.exerciseData)))
}

/** Matches the normalized JSON key used by the bundled phrase loader. */
private fun phraseExerciseCardKey(card: HanziCard): String =
    ru.kuzmin.hanzi.training.phraseAssemblyCardKey(card)

private fun contextExerciseAvailable(
    card: HanziCard,
    type: ExerciseType,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
): Boolean {
    val linked = linkedPhrases(card, phrasePool, type)
    if (linked.none { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_TRANSLATION || translationExerciseAvailable(phrase.translation)) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseOrderWords(phrase, knownPhraseCards, card).orEmpty().size >= 2) &&
                (type != ExerciseType.SENTENCE_STEPS || phraseWords(phrase, knownPhraseCards).orEmpty().size >= 2)
        }) return false
    return when (type) {
        ExerciseType.CONFUSABLE_WORDS -> linked.any {
            type in it.exerciseData || type in it.cardExerciseData[phraseExerciseCardKey(card)].orEmpty()
        } || card.hanzi in confusableOptions
        else -> type.isContextExercise()
    }
}

private fun availableContextExerciseTypes(
    card: HanziCard?,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
): List<ExerciseType> = card?.let { current ->
    contextExerciseTypes.filter { contextExerciseAvailable(current, it, phrasePool, knownPhraseCards) }
} ?: emptyList()

/** Splits the Chinese part of a phrase exclusively into words already known to the learner. */
private fun phraseWords(
    phrase: DictionaryPhrase,
    knownPhraseCards: PhraseVocabulary,
): List<String>? {
    return phraseAssemblyWords(phrase, knownPhraseCards)
}

/** Prefer imported word boundaries; force the current card into a whole token if necessary. */
private fun phraseOrderWords(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary, card: HanziCard): List<String>? {
    return ru.kuzmin.hanzi.training.phraseAssemblyWordsForCard(phrase,vocabulary,card)
}

private fun phraseCanBeRead(phrase: DictionaryPhrase, knownPhraseCards: PhraseVocabulary): Boolean =
    phraseWords(phrase, knownPhraseCards) != null

private val confusableOptions = mapOf(
    "想" to listOf("会", "能", "可以", "要"),
    "会" to listOf("想", "能", "可以", "要"),
    "能" to listOf("想", "会", "可以", "要"),
    "可以" to listOf("想", "会", "能", "要"),
    "再" to listOf("又", "也", "都", "还"),
    "又" to listOf("再", "也", "都", "还"),
)

/** Builds the first, intentionally compact, version of the seven HSK context exercises. */
private fun makeContextQuestion(
    card: HanziCard,
    type: ExerciseType,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: PhraseVocabulary,
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
    sentenceWordsOverride: List<String>? = null,
): TrainingQuestion {
    val related = linkedPhrases(card, phrasePool, type)
        .filter { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseOrderWords(phrase, knownPhraseCards, card).orEmpty().size >= 2)
        }
    check(related.isNotEmpty()) { "Context exercise requires a phrase linked to the current card" }
    val phrase = related.minWith(compareBy<DictionaryPhrase> { phrasePresentationCounts[it.id] ?: 0 }
        .thenBy { it.textKey }.thenBy { it.number })
    if (type == ExerciseType.SENTENCE_ORDER) {
        val words = sentenceWordsOverride ?: checkNotNull(phraseOrderWords(phrase, knownPhraseCards, card))
        val target = card.hanzi.trim().replace(Regex("\\d+$"), "").takeIf { it in words } ?: words.first()
        val task = makeSentenceOrderTask(
            words, target, phraseOrderStreaks[phrase.id] ?: 0,
            knownPhraseCards.distractorWords.map { it.trim().replace(Regex("\\d+$"), "") }, phrase.content,
        )
        return TrainingQuestion(card, type, phrase.translation, words.joinToString(""), emptyList(),
            phrase = phrase, orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
    }
    (phrase.cardExerciseData[phraseExerciseCardKey(card)]?.get(type) ?: phrase.exerciseData[type])?.let { prepared ->
        val preparedOptions = (prepared.options + prepared.correct).filter(String::isNotBlank).distinct().shuffled()
        return TrainingQuestion(
            card = card,
            type = type,
            question = prepared.question,
            correctAnswer = prepared.correct,
            options = preparedOptions,
            phrase = phrase,
            orderingTokens = prepared.orderingTokens,
        )
    }
    val allWords = phrasePool.flatMap { it.linkedHanzi }.filter(String::isNotBlank).distinct()
    fun options(correct: String, candidates: List<String>, fallback: List<String> = emptyList()): List<String> {
        val distractors = (candidates + fallback)
            .asSequence().filter { it.isNotBlank() && it != correct }.distinct().shuffled().take(4).toList()
        return (distractors + correct).distinct().shuffled()
    }
    fun gap(sentence: String, word: String): String = sentence.replaceFirst(word, "____")
    fun splitSentence(value: String): Pair<String, String> {
        val characters = value.filter { it in '\u3400'..'\u9fff' }
        val splitAt = (characters.length / 2).coerceAtLeast(1)
        return characters.take(splitAt) to characters.drop(splitAt)
    }

    return when (type) {
        ExerciseType.SENTENCE_GAP -> {
            val word = card.hanzi
            TrainingQuestion(card, type, gap(phrase.content, word), word, options(word, allWords), phrase = phrase)
        }
        ExerciseType.SENTENCE_ORDER -> error("Sentence assembly is constructed above")
        ExerciseType.SENTENCE_MATCH -> {
            val (start, end) = splitSentence(phrase.content)
            val endings = phrasePool.filter { it.id != phrase.id }.map { splitSentence(it.content).second }
            TrainingQuestion(card, type, "$start …", end, options(end, endings), phrase = phrase)
        }
        ExerciseType.MINI_TEXT -> {
            val text = phrasePool.filter { it.textKey == phrase.textKey }.sortedBy { it.number }
            val fact = text[(card.id % text.size).toInt()]
            val distractors = phrasePool.filter { it.textKey != phrase.textKey }.map { it.translation }
            TrainingQuestion(card, type, text.joinToString("\n") { it.content }, fact.translation, options(fact.translation, distractors), phrase = fact)
        }
        ExerciseType.COLLOCATION -> {
            val word = card.hanzi
            TrainingQuestion(card, type, gap(phrase.content, word), word, options(word, allWords, listOf("个", "口", "家", "块", "点", "本", "只", "杯")), phrase = phrase)
        }
        ExerciseType.CONFUSABLE_WORDS -> {
            TrainingQuestion(
                card, type, gap(phrase.content, card.hanzi), card.hanzi,
                options(card.hanzi, confusableOptions.getValue(card.hanzi)), phrase = phrase,
            )
        }
        ExerciseType.SENTENCE_ERROR -> {
            val correct = phrase.content
            val noTarget = correct.replaceFirst(card.hanzi, "")
            val repeatedTarget = correct.replaceFirst(card.hanzi, card.hanzi + card.hanzi)
            val withoutEnd = correct.dropLastWhile { it !in '\u3400'..'\u9fff' }.dropLast(1) + "。"
            TrainingQuestion(
                card, type, "", correct,
                listOf(correct, noTarget, repeatedTarget, withoutEnd).distinct().shuffled(),
                phrase = phrase,
            )
        }
        else -> error("Not a context exercise: $type")
    }
}

/** Source-only suffixes distinguish homonyms in storage and are never part of the word. */
private fun displayHanzi(value: String): String = value.replace(Regex("(?<=\\p{IsHan})\\d+$"), "")

private fun hanziCharacterCount(hanzi: String): Int =
    hanzi.count { it in '\u3400'..'\u9FFF' }

private fun ExerciseType.hanziIsQuestion() = this == ExerciseType.HANZI_TO_TRANSLATION ||
    this == ExerciseType.HANZI_TO_PINYIN || this == ExerciseType.HANZI_TO_TONES

private fun ExerciseType.isAudioExercise() = this == ExerciseType.AUDIO_TO_HANZI || this == ExerciseType.AUDIO_TO_TRANSLATION

private fun exerciseTypeFor(
    card: HanziCard?,
    cards: List<HanziCard>,
    previous: ExerciseType?,
    audioExercisesEnabled: Boolean = false,
    writableHanzi: Set<String> = emptySet(),
    contextExercises: List<ExerciseType> = emptyList(),
    firstReviewHistory: List<ExerciseAnswerStats>? = null,
): ExerciseType {
    if (card == null) return ExerciseType.HANZI_TO_TRANSLATION
    val available = ExerciseType.entries.filter { type ->
        !type.isWordMatching() && (!type.isContextExercise() || type in contextExercises) &&
            (!type.isAudioExercise() || audioExercisesEnabled) &&
            (type != ExerciseType.WRITE_HANZI || card.hanzi.any { it.toString() in writableHanzi }) &&
            isUnambiguousExercise(card, cards, type)
    }
    firstReviewHistory?.let { history -> worstReviewExercise(history, available)?.let { return it } }
    val alternatives = available.filter { it != previous }
    val candidates = alternatives.ifEmpty { available }.ifEmpty { listOf(ExerciseType.HANZI_TO_TRANSLATION) }
    val contextualCandidates = candidates.filter(ExerciseType::isContextExercise)
    if (contextualCandidates.isNotEmpty() && Random.nextInt(4) == 0) return contextualCandidates.random()
    // Drawing takes longer than a multiple-choice question. Give eligible
    // single HSK-1 characters a visible, but not dominant, 25% chance.
    if (ExerciseType.WRITE_HANZI in candidates && Random.nextInt(4) == 0) return ExerciseType.WRITE_HANZI
    return candidates.filter { it != ExerciseType.WRITE_HANZI }.ifEmpty { candidates }.random()
}

/** Avoids prompts for which several cards would be valid answers. */
private fun isUnambiguousExercise(card: HanziCard, cards: List<HanziCard>, type: ExerciseType): Boolean = when (type) {
    ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION ->
        cards.count { it.pinyin.normalized() == card.pinyin.normalized() } == 1
    ExerciseType.TRANSLATION_TO_HANZI ->
        cards.filter { it.translation.normalized() == card.translation.normalized() }.map { it.hanzi }.distinct().size == 1
    ExerciseType.TRANSLATION_TO_PINYIN ->
        cards.filter { it.translation.normalized() == card.translation.normalized() }.map { it.pinyin.normalized() }.distinct().size == 1
    ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN,
    ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION, ExerciseType.WRITE_HANZI, ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH,
    ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.SENTENCE_MATCH,
    ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
    ExerciseType.SENTENCE_ERROR, ExerciseType.SENTENCE_STEPS -> true
    ExerciseType.WORD_ASSEMBLY -> ru.kuzmin.hanzi.training.canAssembleWord(ru.kuzmin.hanzi.data.cardHanziKey(card.hanzi))
    ExerciseType.HANZI_TO_TONES -> canBuildToneExercise(card.pinyin)
}

private fun String.normalized() = trim().lowercase().replace(Regex("\\s+"), " ")

@Composable private fun Result(summary: TrainingSummary, repeat: () -> Unit, finish: () -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    BackButton(onBack, Modifier.align(Alignment.Start))
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    Text("Результат", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); Spacer(Modifier.height(24.dp)); Text("${summary.accuracy}%", fontSize = 70.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary); Text(tr("${summary.correct} из ${summary.total} правильно", "${summary.correct} out of ${summary.total} correct"), style = MaterialTheme.typography.titleLarge)
    if (summary.wrongCards.isNotEmpty()) { Spacer(Modifier.height(22.dp)); Button(onClick = repeat, modifier = Modifier.fillMaxWidth()) { Text(tr("Повторить ошибки (${summary.wrongCards.size})", "Repeat mistakes (${summary.wrongCards.size})")) } }; OutlinedButton(onClick = finish, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Закончить") }
    }
}

@Composable
private fun LanguagePickerDialog(selected: AppLanguage, dismiss: () -> Unit, select: (AppLanguage) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Язык приложения", "App language")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { language ->
                    OutlinedButton(
                        onClick = { select(language) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (language == selected) ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ButtonDefaults.outlinedButtonColors(),
                    ) { Text(language.displayName) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена", "Cancel")) } },
    )
}

@Composable private fun SetDialog(dismiss: () -> Unit, save: (String, String) -> Unit) { var name by remember { mutableStateOf("") }; var description by remember { mutableStateOf("") }; AlertDialog(onDismissRequest = dismiss, title = { Text("Новый словарь") }, text = { Column { OutlinedTextField(name, { name = it }, label = { Text("Название") }, modifier = Modifier.testTag("dialog.set.name")); OutlinedTextField(description, { description = it }, label = { Text("Описание") }, modifier = Modifier.testTag("dialog.set.description")) } }, confirmButton = { Button(onClick = { save(name, description) }, enabled = name.isNotBlank(), modifier = Modifier.testTag("dialog.set.create")) { Text("Создать") } }, dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } }) }

@Composable private fun SetNameDialog(currentName: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var name by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Название словаря") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true) },
        confirmButton = { Button(onClick = { save(name) }, enabled = name.isNotBlank()) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun CardDialog(
    card: HanziCard?,
    englishTranslation: String,
    errorText: String? = null,
    dismiss: () -> Unit,
    save: (String, String, String, String, String, String) -> Unit,
) {
    var h by remember { mutableStateOf(card?.hanzi.orEmpty()) }
    var p by remember { mutableStateOf(card?.pinyin.orEmpty()) }
    var russianTranslation by remember { mutableStateOf(card?.translation.orEmpty()) }
    var englishTranslationValue by remember { mutableStateOf(englishTranslation) }
    var note by remember { mutableStateOf(card?.note.orEmpty()) }
    var partOfSpeech by remember { mutableStateOf(card?.partOfSpeech.orEmpty()) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (card == null) "Новая карточка" else "Изменить карточку") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (card?.isSystem == true) Text(tr(
                    "Исправление действует во всех словарях. Прогресс и таймеры сохраняются. Связанные фразы автоматически не изменяются.",
                    "The correction applies in every dictionary. Progress and timers are preserved. Related phrases are not changed automatically.",
                ), style = MaterialTheme.typography.bodySmall)
                if (errorText != null) Text(errorText, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(h, { h = it }, label = { Text("Иероглиф или слово") }, modifier = Modifier.testTag("dialog.card.hanzi"))
                OutlinedTextField(p, { p = it }, label = { Text("Пиньинь") }, modifier = Modifier.testTag("dialog.card.pinyin"))
                OutlinedTextField(russianTranslation, { russianTranslation = it }, label = { Text("Перевод на русский") }, modifier = Modifier.testTag("dialog.card.translation"))
                OutlinedTextField(englishTranslationValue, { englishTranslationValue = it }, label = { Text("Перевод на английский (необязательно)") })
                OutlinedTextField(partOfSpeech, { partOfSpeech = it }, label = { Text("Часть речи") })
                OutlinedTextField(note, { note = it }, label = { Text("Заметка") })
            }
        },
        confirmButton = { Button(onClick = { save(h, p, russianTranslation, englishTranslationValue, note, partOfSpeech) }, enabled = h.isNotBlank() && p.isNotBlank() && russianTranslation.isNotBlank(), modifier = Modifier.testTag("dialog.card.save")) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun CardConflictDialog(
    draft: CardDraft,
    candidates: List<HanziCard>,
    dismiss: () -> Unit,
    useExisting: (HanziCard) -> Unit,
    createNew: () -> Unit,
) {
    val sameTranslationExists = candidates.any { it.translation.trim().equals(draft.translation.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Слово уже есть в базе") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Для «${draft.hanzi}» найдены карточки. Используйте существующую карточку, чтобы её прогресс был общим:", "Cards were found for “${draft.hanzi}”. Use an existing card to share its learning progress:"))
                candidates.forEach { card ->
                    OutlinedButton(onClick = { useExisting(card) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${card.pinyin} — ${card.translation}", fontWeight = FontWeight.Medium)
                            Text(if (card.isSystem) "Системная карточка" else "Пользовательская карточка", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (sameTranslationExists) {
                    Text(tr("Создание дубликата недоступно: новая карточка должна отличаться переводом.", "A duplicate cannot be created: the new card must have a different translation."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(tr("Новая карточка: ${draft.pinyin} — ${draft.translation}", "New card: ${draft.pinyin} — ${draft.translation}"), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = createNew, enabled = !sameTranslationExists) { Text("Создать новую") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun PhraseDialog(
    phrase: DictionaryPhrase?,
    setId: Long,
    cards: List<HanziCard>,
    dismiss: () -> Unit,
    save: (DictionaryPhrase, List<Long>) -> Unit,
) {
    var textKey by remember { mutableStateOf(phrase?.textKey.orEmpty()) }
    var number by remember { mutableStateOf(phrase?.number?.toString() ?: "1") }
    var content by remember { mutableStateOf(phrase?.content.orEmpty()) }
    var pinyin by remember { mutableStateOf(phrase?.pinyin.orEmpty()) }
    var translation by remember { mutableStateOf(phrase?.translation.orEmpty()) }
    var words by remember { mutableStateOf(phrase?.linkedHanzi?.joinToString(", ").orEmpty()) }
    var construction by remember { mutableStateOf(phrase?.construction.orEmpty()) }
    var exerciseTypesText by remember { mutableStateOf(phrase?.exerciseTypes?.joinToString(", ") { it.name }.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }
    val phraseNumber = number.toIntOrNull()
    val isEnglish = LocalAppLanguage.current == AppLanguage.ENGLISH
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (phrase == null) "Новая фраза" else "Изменить фразу") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(textKey, { textKey = it }, label = { Text(tr("Текст: название или код", "Text: name or code")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(number, { number = it.filter(Char::isDigit) }, label = { Text(tr("Номер фразы в тексте", "Phrase number in the text")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(content, { content = it }, label = { Text(tr("Фраза или текст", "Phrase or text")) }, minLines = 3, modifier = Modifier.fillMaxWidth().testTag("dialog.phrase.content"))
                OutlinedTextField(pinyin, { pinyin = it }, label = { Text("Пиньинь") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(translation, { translation = it }, label = { Text("Перевод") }, minLines = 2, modifier = Modifier.fillMaxWidth().testTag("dialog.phrase.translation"))
                OutlinedTextField(
                    words,
                    { words = it },
                    label = { Text(tr("Слова из словаря", "Words from the dictionary")) },
                    supportingText = { Text(tr("Перечислите иероглифы через запятую: 我, 喜欢, 喝, 茶", "List characters separated by commas: 我, 喜欢, 喝, 茶")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    construction,
                    { construction = it },
                    label = { Text(tr("Конструкция / шаблон", "Construction / pattern")) },
                    supportingText = { Text(tr("Например: подлежащее + 喜欢 + глагол + дополнение", "Example: subject + 喜欢 + verb + object")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    exerciseTypesText,
                    { exerciseTypesText = it },
                    label = { Text(tr("Типы упражнений", "Exercise types")) },
                    supportingText = { Text(tr("Через запятую, например: SENTENCE_ORDER, SENTENCE_GAP. Пусто — только поддерживаемые автоматически.", "Comma-separated, for example: SENTENCE_ORDER, SENTENCE_GAP. Leave blank for automatically supported exercises.")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                validationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val requestedWords = words.split(',', '、', ';', '\n').map(String::trim).filter(String::isNotBlank)
                    val cardsByHanzi = cards.associateBy { it.hanzi }
                    val unknownWords = requestedWords.filter { it !in cardsByHanzi }
                    val requestedExerciseTypes = exerciseTypesText.split(',', ';', '\n').map(String::trim).filter(String::isNotBlank).mapNotNull { code -> ExerciseType.entries.firstOrNull { it.name.equals(code, true) } }.toSet()
                    val invalidExerciseTypes = exerciseTypesText.split(',', ';', '\n').map(String::trim).filter(String::isNotBlank).filter { code -> ExerciseType.entries.none { it.name.equals(code, true) } }
                    when {
                        phraseNumber == null || phraseNumber < 1 -> validationError = if (isEnglish) "Enter a phrase number of 1 or greater." else "Укажите номер фразы: 1 или больше."
                        unknownWords.isNotEmpty() -> validationError = if (isEnglish) "Cards not found: ${unknownWords.joinToString(", ")}. Add them to this dictionary first." else "Карточки не найдены: ${unknownWords.joinToString(", ")}. Сначала добавьте их в словарь."
                        invalidExerciseTypes.isNotEmpty() -> validationError = if (isEnglish) "Unknown exercise types: ${invalidExerciseTypes.joinToString(", ")}." else "Неизвестные типы упражнений: ${invalidExerciseTypes.joinToString(", ")}."
                        else -> save(
                            DictionaryPhrase(
                                id = phrase?.id ?: 0,
                                setId = setId,
                                textKey = textKey.trim(),
                                number = phraseNumber,
                                content = content.trim(),
                                pinyin = pinyin.trim(),
                                translation = translation.trim(),
                                construction = construction.trim(),
                                exerciseTypes = requestedExerciseTypes,
                                exerciseData = phrase?.exerciseData.orEmpty(),
                                cardExerciseData = phrase?.cardExerciseData.orEmpty(),
                            ),
                            requestedWords.map { cardsByHanzi.getValue(it).id },
                        )
                    }
                },
                enabled = textKey.isNotBlank() && phraseNumber != null && content.isNotBlank(),
                modifier = Modifier.testTag("dialog.phrase.save"),
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ExerciseBackButton(onClick,modifier)
}

@Composable
private fun ImportDialog(dismiss: () -> Unit, dictionaryName: String? = null, errorText: String? = null,
    import: (List<CardListRow>, Boolean) -> Unit) {
    var text by remember { mutableStateOf("") }
    var correctTranslation by remember { mutableStateOf(false) }
    var promptCopied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val wordListPrompt = tr(WORD_LIST_AI_PROMPT_RU, WORD_LIST_AI_PROMPT_EN)
    val parsed = remember(text) { runCatching { CardListCsv.decode(text) } }
    val rows = parsed.getOrDefault(emptyList())
    var fileError by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            try {
                text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Не удалось открыть файл.")
                }
                fileError = null
            } catch (error: Exception) { fileError = "Не удалось прочитать файл." }
            finally { reading = false }
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Импорт списка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dictionaryName?.let { Text(tr("Словарь: $it", "Dictionary: $it")) }
                errorText?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(tr("Одна строка: иероглиф, пиньинь, перевод", "One line: characters, pinyin, translation"))
                OutlinedButton(onClick = { fileLauncher.launch(arrayOf("*/*")) }, enabled = !reading,
                    modifier = Modifier.testTag("dialog.importList.file")) { Text(tr("Выбрать CSV-файл", "Choose CSV file")) }
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(wordListPrompt))
                    promptCopied = true
                }, modifier = Modifier.fillMaxWidth()) { Text(tr(if (promptCopied) "Промпт скопирован" else "Скопировать промпт для ИИ", if (promptCopied) "Prompt copied" else "Copy prompt for AI")) }
                OutlinedTextField(text, { text = it; fileError = null }, label = { Text(tr("朋友, péngyou, друг", "朋友, péngyou, friend")) }, modifier = Modifier.fillMaxWidth().height(150.dp).testTag("dialog.importList.text"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = correctTranslation, onCheckedChange = { correctTranslation = it },
                        modifier = Modifier.testTag("dialog.importList.correctTranslation"))
                    Text(tr("Исправлять перевод", "Update translation"))
                }
                if (correctTranslation) Text(
                    tr("Перевод и тоны пиньиня системной карточки изменятся во всех словарях, где она используется.",
                        "Built-in card translations and pinyin tones will change in every dictionary using them."),
                    style = MaterialTheme.typography.bodySmall)
                (fileError ?: parsed.exceptionOrNull()?.message)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(tr("Будет добавлено: ${rows.size}", "Will be added: ${rows.size}"), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { import(rows, correctTranslation) }, enabled = rows.isNotEmpty() && !reading && fileError == null,
            modifier = Modifier.testTag("dialog.importList.save")) { Text("Импортировать") } },
        dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("dialog.importList.cancel")) { Text("Отмена") } },
    )
}

@Composable
private fun TextImportDialog(dismiss: () -> Unit, importText: (String) -> TextImportResult) {
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<TextImportResult?>(null) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Импорт текста") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Вставьте китайский текст. Найденные слова будут добавлены в этот словарь без копирования карточек, а полностью распознанные предложения — в его фразы.", "Paste Chinese text. Recognized words will be added to this dictionary without duplicating cards, and fully recognized sentences to its phrases."))
                OutlinedTextField(
                    value = text, onValueChange = { text = it; result = null },
                    label = { Text(tr("Китайский текст", "Chinese text")) }, minLines = 5, maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                result?.let { report ->
                    Text(tr("Распознано: ${report.recognizedOccurrences} вхождений, ${report.recognizedCards.size} уникальных слов.", "Recognized: ${report.recognizedOccurrences} occurrences, ${report.recognizedCards.size} unique words."), color = MaterialTheme.colorScheme.primary)
                    Text(tr("Добавлено фраз: ${report.importedPhraseCount} из ${report.recognisedPhrases.size} полностью распознанных предложений.", "Phrases added: ${report.importedPhraseCount} of ${report.recognisedPhrases.size} fully recognized sentences."), color = MaterialTheme.colorScheme.primary)
                    if (report.unknownFragments.isEmpty()) {
                        Text(tr("Неизвестных фрагментов нет.", "No unknown fragments."), color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text(tr("Не распознано: ${report.unknownFragments.size} фрагм. — ${report.unknownFragments.take(12).joinToString(" · ")}${if (report.unknownFragments.size > 12) " …" else ""}", "Not recognized: ${report.unknownFragments.size} fragments — ${report.unknownFragments.take(12).joinToString(" · ")}${if (report.unknownFragments.size > 12) " …" else ""}"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { result = importText(text) }, enabled = text.any(::isChineseCharacter)) { Text("Импортировать") } },
        dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("dialog.importText.close")) { Text("Закрыть") } },
    )
}

private const val WORD_LIST_AI_PROMPT_RU = """Подготовь список китайских слов для импорта в приложение для изучения китайского.
Верни только строки без нумерации, заголовков и пояснений.
Формат каждой строки: иероглифы, пиньинь с обозначенными тонами, русский перевод.
Разделитель — запятая. Одно слово или устойчивое выражение на строку.
Пример: 朋友, péngyou, друг
"""

private const val WORD_LIST_AI_PROMPT_EN = """Prepare a list of Chinese words for import into a Chinese-learning app.
Return only lines without numbering, headings, or explanations.
Format each line as: Chinese characters, pinyin with tone marks, English translation.
Use a comma as the separator. One word or fixed expression per line.
Example: 朋友, péngyou, friend
"""

private fun analyzeChineseText(text: String, availableCards: List<HanziCard>): TextImportResult {
    val byHanzi = availableCards.groupBy { it.hanzi }
    val lengths = byHanzi.keys.map(String::length).distinct().sortedDescending()
    val recognized = mutableListOf<HanziCard>()
    val unknown = mutableListOf<String>()
    val phrases = mutableListOf<ImportedTextPhrase>()
    splitChineseSentences(text).forEach { sentence ->
        val sentenceCards = mutableListOf<HanziCard>()
        var sentenceHasUnknown = false
        var index = 0
        while (index < sentence.length) {
            if (!isChineseCharacter(sentence[index])) {
                index++
                continue
            }
            val match = lengths.firstNotNullOfOrNull { length ->
                sentence.substring(index, minOf(index + length, sentence.length)).takeIf { it.length == length && it in byHanzi }
            }
            if (match != null) {
                // System cards have priority, so common words stay synchronised with
                // the shared offline dictionary when a user dictionary has a copy.
                val card = byHanzi.getValue(match).first()
                recognized += card
                sentenceCards += card
                index += match.length
            } else {
                unknown += sentence[index].toString()
                sentenceHasUnknown = true
                index++
            }
        }
        if (!sentenceHasUnknown && sentenceCards.isNotEmpty()) {
            phrases += ImportedTextPhrase(
                content = sentence.trim(),
                pinyin = sentenceCards.joinToString(" ") { it.pinyin },
                cardIds = sentenceCards.map { it.id },
            )
        }
    }
    return TextImportResult(recognized.size, recognized.distinctBy { it.id }, unknown, phrases)
}

private fun splitChineseSentences(text: String): List<String> {
    val sentences = mutableListOf<String>()
    var start = 0
    text.forEachIndexed { index, char ->
        if (char in "。！？；.!?;\r\n") {
            text.substring(start, index + 1).trim().takeIf { value -> value.any(::isChineseCharacter) }?.let(sentences::add)
            start = index + 1
        }
    }
    text.substring(start).trim().takeIf { value -> value.any(::isChineseCharacter) }?.let(sentences::add)
    return sentences
}

private fun isChineseCharacter(char: Char): Boolean = char in '\u3400'..'\u9FFF'
