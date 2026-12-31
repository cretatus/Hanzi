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


internal data class CardDraft(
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
        db.clearTrainingPlan()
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
        db.clearTrainingPlan()
        voluntaryReview = false
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        trainingCards = db.getTrainingCards(settings.firstLearningHskLevel, appLanguage.code, learningUserSetId)
        screen = Screen.TRAINING
    }
    fun openLocalTraining(set: CardSet, settings: TrainingSettings) {
        db.clearTrainingPlan()
        voluntaryReview = false
        localTrainingSet = set
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = PhraseVocabulary()
        trainingCards = db.getLocalTrainingCards(set.id, appLanguage.code)
        screen = Screen.TRAINING
    }
    fun openPhraseTraining(set: CardSet, settings: TrainingSettings, newOnly: Boolean = false) {
        db.clearTrainingPlan()
        voluntaryReview = false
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
                ).map { it.hanzi }, settings.newWordsPerPhrase)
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
        db.clearTrainingPlan()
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
                onPrograms = { set -> db.clearTrainingPlan(); openSet(set); screen=Screen.STUDY },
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
                onPrograms = { db.clearTrainingPlan(); screen=Screen.STUDY },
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
                    phraseTrainingCompletionMessage = if (localTrainingMode == LocalTrainingMode.NEW_PHRASES &&
                        settings.skipNewPhrasesWithLearnedWords) {
                        if (appLanguage == AppLanguage.RUSSIAN)
                            "В словаре «${localTrainingSet?.name.orEmpty()}» больше нет новых фраз с невыученными словами."
                        else "There are no more new phrases with unlearned words in “${localTrainingSet?.name.orEmpty()}”."
                    } else "Все фразы словаря «${localTrainingSet?.name.orEmpty()}» выучены."
                    leaveSet()
                },
                matchWordsAfterPhrase = settings.matchWordsAfterPhrase,
                speechWarmupEnabled = settings.speechWarmupEnabled,
                wordExercisesAfterMatching = settings.wordExercisesAfterMatching,
                includeUserPhrasesInMainTraining = settings.includeUserPhrasesInMainTraining,
                hanziFontMode = settings.hanziFontMode,
                voluntaryReview = voluntaryReview,
                skipNewPhrasesWithLearnedWords = settings.skipNewPhrasesWithLearnedWords,
                newWordsPerPhrase = settings.newWordsPerPhrase,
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





internal fun formatReviewInterval(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "ещё не запускался"
    intervalMillis % (24L * 60 * 60 * 1000) == 0L -> "${intervalMillis / (24L * 60 * 60 * 1000)} дн."
    intervalMillis % (60L * 60 * 1000) == 0L -> "${intervalMillis / (60L * 60 * 1000)} ч"
    else -> "${intervalMillis / (60 * 1000)} мин."
}

internal fun formatReviewIntervalEnglish(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "not started"
    intervalMillis < 60L * 60 * 1000 -> "${intervalMillis / (60 * 1000)} min"
    intervalMillis < 24L * 60 * 60 * 1000 -> "${intervalMillis / (60 * 60 * 1000)} h"
    else -> "${intervalMillis / (24 * 60 * 60 * 1000)} d"
}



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
internal fun CardDialog(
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
internal fun PhraseDialog(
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
internal fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ExerciseBackButton(onClick,modifier)
}

@Composable
internal fun ImportDialog(dismiss: () -> Unit, dictionaryName: String? = null, errorText: String? = null, correctionsOnly: Boolean = false,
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
                if (correctionsOnly) Text(tr("Обновляются только существующие карточки во всех словарях. Новые слова не добавляются.",
                    "Only existing cards are updated across dictionaries. No new words are added."))
                errorText?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(tr("Одна строка: иероглиф, пиньинь, перевод", "One line: characters, pinyin, translation"))
                OutlinedButton(onClick = { fileLauncher.launch(arrayOf("*/*")) }, enabled = !reading,
                    modifier = Modifier.testTag("dialog.importList.file")) { Text(tr("Выбрать CSV-файл", "Choose CSV file")) }
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(wordListPrompt))
                    promptCopied = true
                }, modifier = Modifier.fillMaxWidth()) { Text(tr(if (promptCopied) "Промпт скопирован" else "Скопировать промпт для ИИ", if (promptCopied) "Prompt copied" else "Copy prompt for AI")) }
                OutlinedTextField(text, { text = it; fileError = null }, label = { Text(tr("朋友, péngyou, друг", "朋友, péngyou, friend")) }, modifier = Modifier.fillMaxWidth().height(150.dp).testTag("dialog.importList.text"))
                if (!correctionsOnly) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = correctTranslation, onCheckedChange = { correctTranslation = it },
                        modifier = Modifier.testTag("dialog.importList.correctTranslation"))
                    Text(tr("Исправлять перевод", "Update translation"))
                }
                if (correctTranslation || correctionsOnly) Text(
                    tr("Перевод и тоны пиньиня системной карточки изменятся во всех словарях, где она используется.",
                        "Built-in card translations and pinyin tones will change in every dictionary using them."),
                    style = MaterialTheme.typography.bodySmall)
                (fileError ?: parsed.exceptionOrNull()?.message)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(if (correctionsOnly) tr("Строк для исправления: ${rows.size}", "Rows to update: ${rows.size}")
                    else tr("Будет добавлено: ${rows.size}", "Will be added: ${rows.size}"), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { import(rows, correctionsOnly || correctTranslation) }, enabled = rows.isNotEmpty() && !reading && fileError == null,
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
