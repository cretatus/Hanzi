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
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardScheduler
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.SchedulerConfig
import ru.kuzmin.hanzi.training.SwitchableTrainingClock
import ru.kuzmin.hanzi.training.canBuildToneExercise
import ru.kuzmin.hanzi.training.toneOptions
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
import java.util.concurrent.ConcurrentHashMap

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

private enum class Screen { HOME, MODE, SET, CARDS, PHRASES, WRITING, TRAINING, RESULT }
private enum class LocalTrainingMode { WORDS, PHRASES, NEW_PHRASES }

/** One item in a transient dictionary phrase session. */
private data class PhraseQueueEntry(val phraseId: Long, val cardId: Long)

private data class TrainingAdvance(
    val states: Map<Long, ru.kuzmin.hanzi.training.ScheduledCard>,
    val activeIds: List<Long>,
    val round: List<Long>,
    val exerciseType: ExerciseType,
    val correctStreak: Int,
    val deferredFailedExercises: Map<Long, ExerciseType>,
    val phraseQueue: List<PhraseQueueEntry>? = null,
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
 * together only when their original positions are consecutive; all other
 * joins are made explicit with a vertical bar.
 */
private fun sentenceOrderAnswerText(tokens: List<String>): AnnotatedString = buildAnnotatedString {
    fun originalIndex(token: String): Int? = token.substringBefore('|').toIntOrNull()
    fun correctPair(left: String, right: String): Boolean =
        originalIndex(left)?.let { index -> originalIndex(right) == index + 1 } == true

    tokens.forEachIndexed { index, token ->
        val linkedToCorrectNeighbour =
            (index > 0 && correctPair(tokens[index - 1], token)) ||
                (index < tokens.lastIndex && correctPair(token, tokens[index + 1]))
        if (index > 0 && !correctPair(tokens[index - 1], token)) append(" | ")
        pushStyle(SpanStyle(fontWeight = if (linkedToCorrectNeighbour) FontWeight.Bold else FontWeight.Normal))
        append(token.substringAfter('|'))
        pop()
    }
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
) {
    MaterialText(
        text = translateFixedUiText(LocalAppLanguage.current, text),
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
private fun HanziApp(db: HanziDatabase, clock: ru.kuzmin.hanzi.training.TrainingClock) {
    var sets by remember { mutableStateOf(db.getSets()) }
    var dashboard by remember { mutableStateOf(db.getDashboardStats()) }
    var selected by remember { mutableStateOf<CardSet?>(null) }
    var cards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    var result by remember { mutableStateOf<TrainingSummary?>(null) }
    var newSet by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<HanziCard?>(null) }
    var cardDialog by remember { mutableStateOf(false) }
    var importer by remember { mutableStateOf(false) }
    var textImporter by remember { mutableStateOf(false) }
    var setNameEditor by remember { mutableStateOf(false) }
    var cardConflictCandidates by remember { mutableStateOf(emptyList<HanziCard>()) }
    var pendingCardDraft by remember { mutableStateOf<CardDraft?>(null) }
    var trainingSettings by remember { mutableStateOf(db.getTrainingSettings()) }
    var trainingCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    // A dictionary session is deliberately transient: only card progress is shared
    // with the main programme, never its current round or stack composition.
    var localTrainingSet by remember { mutableStateOf<CardSet?>(null) }
    var localTrainingMode by remember { mutableStateOf(LocalTrainingMode.WORDS) }
    var localTrainingPhrases by remember { mutableStateOf(emptyList<DictionaryPhrase>()) }
    var localPhraseKnownCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var phrases by remember { mutableStateOf(emptyList<DictionaryPhrase>()) }
    var phraseEditor by remember { mutableStateOf<DictionaryPhrase?>(null) }
    var phraseDialog by remember { mutableStateOf(false) }
    var deleteSetDialog by remember { mutableStateOf(false) }
    var appLanguage by remember { mutableStateOf(db.getApplicationLanguage()) }
    var learningUserSetId by remember { mutableStateOf(db.getLearningUserSetId()) }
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
        dashboard = db.getDashboardStats()
        trainingSettings = db.getTrainingSettings()
        learningUserSetId = db.getLearningUserSetId()
    }
    fun openSet(set: CardSet) { selected = set; cards = db.getCards(set.id, appLanguage.code); phrases = db.getPhrases(set.id, appLanguage.code); screen = Screen.SET }
    fun leaveSet() {
        selected = null
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = emptyList()
        // Exporting a large backup reads the database on a worker thread.  Do not
        // synchronously reload dashboard data on the main thread at the same time:
        // the Back button must always leave this screen immediately.
        if (!progressExportInProgress) reloadSets()
        screen = Screen.HOME
    }
    fun openTraining(settings: TrainingSettings) {
        localTrainingSet = null
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = emptyList()
        trainingCards = db.getTrainingCards(settings.firstLearningHskLevel, appLanguage.code, learningUserSetId)
        screen = Screen.TRAINING
    }
    fun openLocalTraining(set: CardSet, settings: TrainingSettings) {
        localTrainingSet = set
        localTrainingMode = LocalTrainingMode.WORDS
        localTrainingPhrases = emptyList()
        localPhraseKnownCards = emptyList()
        trainingCards = db.getLocalTrainingCards(set.id, appLanguage.code)
        screen = Screen.TRAINING
    }
    fun openPhraseTraining(set: CardSet, settings: TrainingSettings, newOnly: Boolean = false) {
        scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                val allPhrases = db.getPhraseTrainingPhrases(set.id, appLanguage.code, settings.phraseTrainingUserTextsOnly)
                val phraseStreaks = db.getPhraseLearningStreaks()
                val phrasePool = if (newOnly) allPhrases.filter {
                    (phraseStreaks[it.id] ?: 0) < settings.phraseCorrectAnswersRequired
                } else allPhrases
                val knownCards = db.getKnownPhraseCards(settings.firstLearningHskLevel, emptySet(), appLanguage.code)
                val phraseCards = db.getPhraseTrainingCards(set.id, appLanguage.code, settings.phraseTrainingUserTextsOnly).filter { card ->
                    linkedPhrases(card, phrasePool, ExerciseType.SENTENCE_ORDER).any { phrase -> phraseCanBeRead(phrase, knownCards) }
                }
                Triple(phrasePool, knownCards, phraseCards)
            }
            localTrainingSet = set
            localTrainingMode = if (newOnly) LocalTrainingMode.NEW_PHRASES else LocalTrainingMode.PHRASES
            localTrainingPhrases = prepared.first
            localPhraseKnownCards = prepared.second
            trainingCards = prepared.third
            screen = Screen.TRAINING
        }
    }
    fun goBack() {
        when (screen) {
            Screen.CARDS, Screen.PHRASES, Screen.WRITING -> screen = Screen.SET
            Screen.HOME -> Unit
            else -> leaveSet()
        }
    }
    val exportProgressLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            progressExportInProgress = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { db.exportProgressSnapshot() }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(snapshot) }
                        ?: error("Не удалось открыть выбранный файл.")
                }
                progressTransferMessage = "Прогресс экспортирован в JSON-файл."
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
                    val snapshot = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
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
                learningUserSetId,
                { detailedStatsOpen = true },
                { set ->
                    val newSelection = if (learningUserSetId == set.id) null else set.id
                    db.setLearningUserSetId(newSelection)
                    learningUserSetId = newSelection
                },
                { set -> trainingSettings?.let { openLocalTraining(set, it) } },
                { set, newOnly -> trainingSettings?.let { openPhraseTraining(set, it, newOnly) } },
                appLanguage, { language ->
                    db.setApplicationLanguage(language)
                    appLanguage = language
                    selected?.let { cards = db.getCards(it.id, language.code) }
                    selected?.let { phrases = db.getPhrases(it.id, language.code) }
                    trainingSettings?.let { trainingCards = db.getTrainingCards(it.firstLearningHskLevel, language.code, learningUserSetId) }
                },
            )
            Screen.MODE -> TrainingModePage(
                savedSettings = trainingSettings,
                onCancel = ::leaveSet,
                onExportProgress = {
                    progressExportInProgress = true
                    exportProgressLauncher.launch("hanzi-progress.json")
                },
                onImportProgress = { importProgressLauncher.launch(arrayOf("application/json", "text/plain")) },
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
                        db.saveTrainingSettings(settings)
                        trainingSettings = settings
                        openTraining(settings)
                    }
                },
            )
            Screen.SET -> selected?.let { set -> SetPage(
                db.getSets().firstOrNull { it.id == set.id } ?: set, cards, phrases.size, ::goBack,
                { screen = Screen.CARDS }, { editor = null; cardDialog = true }, { importer = true }, { textImporter = true },
                { setNameEditor = true }, { deleteSetDialog = true }, { screen = Screen.WRITING }, { screen = Screen.PHRASES },
            ) }
            Screen.CARDS -> selected?.let { set -> CardsPage(cards, db.getScheduledCards(set.id).associateBy { it.cardId }, clock.nowMillis(), set.isReadOnly, { screen = Screen.SET },
                { card -> editor = card.copy(translation = db.getCardTranslation(card.id, AppLanguage.RUSSIAN.code) ?: card.translation); cardDialog = true }, { card -> db.deleteCard(set.id, card.id); cards = db.getCards(set.id, appLanguage.code); reloadSets() },
                { editor = null; cardDialog = true }, { card -> cardInfo = card }) }
            Screen.PHRASES -> selected?.let { set -> PhrasesPage(
                setName = set.name,
                phrases = phrases,
                learnedPhraseIds = db.getLearnedPhraseIds(phrases.map { it.id }, trainingSettings?.phraseCorrectAnswersRequired ?: 3),
                readOnly = set.isReadOnly,
                onBack = { screen = Screen.SET },
                onAdd = { phraseEditor = null; phraseDialog = true },
                onEdit = { phraseEditor = it; phraseDialog = true },
                onDelete = { phrase -> db.deletePhrase(phrase.id); phrases = db.getPhrases(set.id, appLanguage.code) },
                onInfo = { phrase -> phraseInfo = phrase },
            ) }
            Screen.WRITING -> WritingPracticePage(
                onBack = { screen = Screen.SET },
                allowedHanzi = cards.flatMap { card -> card.hanzi.map(Char::toString) }.toSet(),
            )
            Screen.TRAINING -> trainingSettings?.let { settings -> Training(
                trainingCards,
                localTrainingSet?.let { set -> if (localTrainingMode != LocalTrainingMode.WORDS) db.getPhraseTrainingScheduledCards(set.id) else db.getLocalScheduledTrainingCards(set.id) }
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
        dismiss = { cardDialog = false },
    ) { h, p, t, en, n, partOfSpeech ->
        val draft = CardDraft(h, p, t, en, n, partOfSpeech, editor?.id)
        val candidates = db.findCardsByHanzi(h).filter { it.id != editor?.id }
        if (candidates.isEmpty()) {
            val cardId = editor?.let {
                db.updateCard(it.copy(hanzi = h, pinyin = p, translation = t, note = n, partOfSpeech = partOfSpeech)); it.id
            } ?: db.addCard(set.id, h, p, t, n, partOfSpeech)
            db.saveCardTranslation(cardId, AppLanguage.ENGLISH.code, en)
            cards = db.getCards(set.id, appLanguage.code); reloadSets(); cardDialog = false
        } else {
            pendingCardDraft = draft
            cardConflictCandidates = candidates
            cardDialog = false
        }
    } }
    pendingCardDraft?.let { draft -> selected?.let { set -> CardConflictDialog(
        draft = draft,
        candidates = cardConflictCandidates,
        dismiss = { pendingCardDraft = null; cardConflictCandidates = emptyList() },
        useExisting = { existing ->
            if (draft.replacingCardId == null) db.linkExistingCard(set.id, existing.id)
            else db.replaceCardInSet(set.id, draft.replacingCardId, existing.id)
            cards = db.getCards(set.id, appLanguage.code); reloadSets(); pendingCardDraft = null; cardConflictCandidates = emptyList()
        },
        createNew = {
            val cardId = if (draft.replacingCardId == null) {
                db.addCard(set.id, draft.hanzi, draft.pinyin, draft.translation, draft.note, draft.partOfSpeech)
            } else {
                db.updateCard(cards.first { it.id == draft.replacingCardId }.copy(hanzi = draft.hanzi, pinyin = draft.pinyin, translation = draft.translation, note = draft.note, partOfSpeech = draft.partOfSpeech))
                draft.replacingCardId
            }
            db.saveCardTranslation(cardId, AppLanguage.ENGLISH.code, draft.translationEnglish)
            cards = db.getCards(set.id, appLanguage.code); reloadSets(); pendingCardDraft = null; cardConflictCandidates = emptyList()
        },
    ) } }
    if (importer) selected?.let { set -> ImportDialog({ importer = false }) { rows ->
        db.importCardsLinkingExisting(set.id, rows); cards = db.getCards(set.id, appLanguage.code); reloadSets(); importer = false
    } }
    if (textImporter) selected?.let { set -> TextImportDialog(
        dismiss = { textImporter = false },
        importText = { text ->
            val result = analyzeChineseText(text, db.getTextImportCards())
            val importedPhraseCount = db.importRecognizedText(
                set.id,
                result.recognizedCards.map { it.id },
                result.recognisedPhrases,
            )
            cards = db.getCards(set.id, appLanguage.code)
            reloadSets()
            result.copy(importedPhraseCount = importedPhraseCount)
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
        setId = set.id,
        cards = cards,
        dismiss = { phraseDialog = false },
        save = { phrase, linkedCardIds ->
            db.savePhrase(phrase, linkedCardIds)
            phrases = db.getPhrases(set.id, appLanguage.code)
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
        writingProgress = card.hanzi.map(Char::toString).associateWith { db.getWritingProgress(card.id, it) },
        correctAnswersRequired = trainingSettings?.wordCorrectAnswersRequired ?: 5,
        minimumReviewIntervalMillis = trainingSettings?.minReviewIntervalMillis ?: 24L * 60 * 60 * 1000,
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
        correctAnswersRequired = trainingSettings?.phraseCorrectAnswersRequired ?: 3,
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
    learningUserSetId: Long?,
    onDetailedStats: () -> Unit,
    onToggleLearningSet: (CardSet) -> Unit,
    onLearnSet: (CardSet) -> Unit,
    onLearnPhrases: (CardSet, Boolean) -> Unit,
    language: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val visibleSets = sets.filterNot { it.name == "Общий китайский" }
    var learningChoiceSet by remember { mutableStateOf<CardSet?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp).testTag("home.list"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (settings == null) {
                    Button(onClick = onMode, modifier = Modifier.weight(1f).testTag("home.learningMode")) { Text(tr("Начать обучение", "Start learning")) }
                } else {
                    OutlinedButton(onClick = onMode, modifier = Modifier.weight(1f).testTag("home.learningMode")) { Text(tr("Режим обучения", "Learning mode")) }
                    Button(onClick = onContinue, modifier = Modifier.weight(1f).testTag("home.continue")) { Text(tr("Продолжить обучение", "Continue learning")) }
                }
                LanguageMenuButton(language, onSelectLanguage)
            }
        }
        item { Text(tr("Статистика", "Statistics"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { DashboardPanels(stats, onDetailedStats) }
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Словари", "Dictionaries"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${visibleSets.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        items(visibleSets, key = { it.id }) { set ->
            SetTile(
                set = set,
                modifier = Modifier.fillMaxWidth(),
                learningSelected = learningUserSetId == set.id,
                onToggleLearning = if (!set.isReadOnly && set.name != "Extra") ({ onToggleLearningSet(set) }) else null,
                learningToggleEnabled = set.unintroducedCards > 0,
                onLearn = { learningChoiceSet = set },
                learningSessionAvailable = settings != null,
                onClick = { onOpen(set) },
            )
        }
        item { OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth().testTag("home.createDictionary")) { Text(tr("+ Новый словарь", "+ New dictionary")) } }
    }
    learningChoiceSet?.let { set -> LearnDictionaryDialog(
        set = set,
        learningAvailable = settings != null && set.cardCount > 0,
        onWords = { learningChoiceSet = null; onLearnSet(set) },
        onAllPhrases = { learningChoiceSet = null; onLearnPhrases(set, false) },
        onNewPhrases = { learningChoiceSet = null; onLearnPhrases(set, true) },
        dismiss = { learningChoiceSet = null },
    ) }
}

@Composable
private fun LearnDictionaryDialog(
    set: CardSet,
    learningAvailable: Boolean,
    onWords: () -> Unit,
    onAllPhrases: () -> Unit,
    onNewPhrases: () -> Unit,
    dismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = dismiss,
    title = { Text(tr("Учить", "Study")) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(set.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onWords, enabled = learningAvailable, modifier = Modifier.fillMaxWidth()) { Text(tr("Слова", "Words")) }
            Button(onClick = onAllPhrases, enabled = learningAvailable, modifier = Modifier.fillMaxWidth()) { Text(tr("Все фразы", "All phrases")) }
            Button(onClick = onNewPhrases, enabled = learningAvailable, modifier = Modifier.fillMaxWidth()) { Text(tr("Новые фразы", "New phrases")) }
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
            modifier = Modifier.size(46.dp).testTag("home.language"),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp),
        ) {
            MaterialText(if (language == AppLanguage.RUSSIAN) "🇷🇺" else "🇬🇧", fontSize = 23.sp)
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
    var knownHsk by remember(savedSettings) { mutableIntStateOf(savedSettings?.knownHskLevel ?: 0) }
    var stackSize by remember(savedSettings) { mutableIntStateOf((savedSettings?.workingStackSize ?: 20).coerceIn(5, 50)) }
    var minimumIntervalHours by remember(savedSettings) { mutableIntStateOf(((savedSettings?.minReviewIntervalMillis ?: 24L * 60 * 60 * 1000) / (60 * 60 * 1000)).toInt().coerceIn(1, 72)) }
    var studyShare by remember(savedSettings) { mutableFloatStateOf(((savedSettings?.studyShare ?: 0.5) * 100).toFloat()) }
    var autoPronounce by remember(savedSettings) { mutableStateOf(savedSettings?.autoPronounce ?: true) }
    var phraseTrainingUserTextsOnly by remember(savedSettings) { mutableStateOf(savedSettings?.phraseTrainingUserTextsOnly ?: false) }
    var wordCorrectAnswersRequired by remember(savedSettings) { mutableIntStateOf((savedSettings?.wordCorrectAnswersRequired ?: 5).coerceIn(1, 10)) }
    var phraseCorrectAnswersRequired by remember(savedSettings) { mutableIntStateOf((savedSettings?.phraseCorrectAnswersRequired ?: 3).coerceIn(1, 10)) }
    var resetRequested by remember { mutableStateOf(false) }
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
        Text(
            if (hasProgress) tr("Изменение уровня HSK недоступно: оно изменило бы состав программы с уже сохранённым прогрессом.", "The HSK level cannot be changed because it would alter an existing learning plan.")
            else tr("Выберите уже известный уровень. В программу попадут слова со следующего уровня HSK.", "Choose the level you already know. Words from the next HSK level will be added to the learning plan."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(tr("Ваш уровень HSK", "Your HSK level"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items((0..6).toList()) { level ->
                val label = if (level == 0) tr("Начинаю", "Beginner") else "HSK-$level"
                OutlinedButton(
                    onClick = { knownHsk = level },
                    enabled = !hasProgress && editable,
                    colors = if (knownHsk == level) ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ButtonDefaults.outlinedButtonColors(),
                ) { Text(label) }
            }
        }
        Text(
            if (knownHsk == 0) tr("Будут изучаться HSK-1 — HSK-6.", "HSK-1 through HSK-6 will be learned.")
            else tr("Будут изучаться слова начиная с HSK-${knownHsk + 1}.", "Words from HSK-${knownHsk + 1} onward will be learned."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            onValueChange = { wordCorrectAnswersRequired = it.roundToInt().coerceIn(1, 10) },
            valueRange = 1f..10f,
            steps = 8,
            enabled = editable,
        )
        Text(tr("Правильных ответов подряд для изучения фразы: $phraseCorrectAnswersRequired", "Consecutive correct answers to learn a phrase: $phraseCorrectAnswersRequired"), fontWeight = FontWeight.Medium)
        Slider(
            value = phraseCorrectAnswersRequired.toFloat(),
            onValueChange = { phraseCorrectAnswersRequired = it.roundToInt().coerceIn(1, 10) },
            valueRange = 1f..10f,
            steps = 8,
            enabled = editable,
        )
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
        if (resetRequested) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    tr("После нажатия «Принять» будет очищен весь прогресс: ответы, очередь и таймеры повторения. Словари и карточки останутся без изменений.", "After you tap Apply, all progress will be cleared: answers, queue, and review timers. Dictionaries and cards will remain unchanged."),
                    modifier = Modifier.padding(14.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        progressTransferMessage?.let { message ->
            Text(
                message,
                color = if (message.startsWith("Не удалось")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(
            onClick = {
                onApply(
                    TrainingSettings(
                        knownHsk, stackSize, autoPronounce, minimumIntervalHours * 60L * 60 * 1000,
                        studyShare / 100.0, phraseTrainingUserTextsOnly,
                        wordCorrectAnswersRequired, phraseCorrectAnswersRequired,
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
        Text(
            tr("Резервная копия прогресса", "Progress backup"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
        )
        Text(
            tr("Файл содержит все данные состояния в читаемом JSON: словари, карточки, очереди, таймеры, настройки и историю ответов.", "The readable JSON file contains all state data: dictionaries, cards, queues, timers, settings, and answer history."),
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
        DashboardPanel(tr("Знания", "Knowledge"), Modifier.weight(1f), onOpen) { DashboardMetrics(stats.total) }
        DashboardPanel(tr("30 дней", "30 days"), Modifier.weight(1f), onOpen) {
            DashboardMetrics(stats.month, stats.monthDayCount)
        }
        DashboardPanel(tr("Сегодня", "Today"), Modifier.weight(1f), onOpen) { DashboardMetrics(stats.today) }
    }
}

@Composable
private fun DashboardMetrics(metrics: LearningMetrics, averageOverDays: Int? = null) {
    fun display(value: Int): String = if (averageOverDays == null) "$value" else String.format(Locale.US, "%.1f", value.toDouble() / averageOverDays)
    Text("${display(metrics.exercises)} ${tr("упр.", "ex.")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("${display(metrics.newWords)} ${tr("новых", "new")}", style = MaterialTheme.typography.labelSmall)
    Text("${display(metrics.learnedWords)} ${tr("выучено", "learned")}", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun DashboardPanel(title: String, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(10.dp)) {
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
                            Text(tr("Очередь — новые: ${dictionary.newQueue}, изучаются: ${dictionary.learning}, ждут: ${dictionary.waiting}, доступны: ${dictionary.due}, освоены: ${dictionary.mastered}", "Queue — new: ${dictionary.newQueue}, learning: ${dictionary.learning}, waiting: ${dictionary.waiting}, due: ${dictionary.due}, mastered: ${dictionary.mastered}"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                HorizontalDivider()
                Text(tr("Упражнения", "Exercises"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (stats.exerciseStats.isEmpty()) Text(tr("Ответов пока нет", "No answers yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                stats.exerciseStats.forEach { item ->
                    val title = ExerciseType.entries.firstOrNull { it.name == item.exerciseType }?.title ?: item.exerciseType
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
        Text(tr("Выполнено упражнений: ${value.exercises}", "Exercises completed: ${value.exercises}"))
        Text(tr("Верно: ${value.correct}; ошибок: ${value.errors}; точность: $accuracy%", "Correct: ${value.correct}; errors: ${value.errors}; accuracy: $accuracy%"))
        Text(tr("Новых карточек: ${value.newCards}; из них выучено: ${value.learnedFromNewCards}", "New cards: ${value.newCards}; learned among them: ${value.learnedFromNewCards}"))
        Text(tr("Выучено всего: ${value.learnedCards}; успешных повторений: ${value.successfulReviews}", "Learned total: ${value.learnedCards}; successful reviews: ${value.successfulReviews}"))
        if (showAverage) Text(tr("Среднее за день (${value.dayCount} дн.): ${formatDaily(value.exercises, value.dayCount)} упражнений, ${formatDaily(value.newCards, value.dayCount)} новых, ${formatDaily(value.learnedCards, value.dayCount)} выучено, ${formatDaily(value.successfulReviews, value.dayCount)} повторений", "Daily average (${value.dayCount} days): ${formatDaily(value.exercises, value.dayCount)} exercises, ${formatDaily(value.newCards, value.dayCount)} new, ${formatDaily(value.learnedCards, value.dayCount)} learned, ${formatDaily(value.successfulReviews, value.dayCount)} reviews"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    learningSelected: Boolean,
    onToggleLearning: (() -> Unit)?,
    learningToggleEnabled: Boolean,
    onLearn: () -> Unit,
    learningSessionAvailable: Boolean,
    onClick: () -> Unit,
) {
    // A mastered card has no active timer, but it is still an introduced and
    // learned card.  It must not look like an untouched, grey card.
    val learnedPercent = if (set.cardCount == 0) 0 else set.learnedCards * 100 / set.cardCount
    val inRotationFraction = if (set.cardCount == 0) 0f else (set.trainingCards + set.learnedCards).toFloat() / set.cardCount
    val learnedFraction = if (set.cardCount == 0) 0f else set.learnedCards.toFloat() / set.cardCount
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(142.dp)
            .clip(shape)
            .background(Color(0xFF5D636D))
            .clickable(onClick = onClick),
    ) {
        // Grey means not yet selected for learning. Yellow is a card currently
        // being learned (including a due review); green is learned, either on
        // a future review timer or already mastered.
        Box(Modifier.fillMaxHeight().fillMaxWidth(inRotationFraction).background(Color(0xFFE8AD2C)))
        Box(Modifier.fillMaxHeight().fillMaxWidth(learnedFraction).background(Color(0xFF25986D)))
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(set.name, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${set.cardCount} ${pluralNoun(set.cardCount, "слово", "слова", "слов", "word", "words")} (${set.introducedCards} / ${set.learnedCards})", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("$learnedPercent% выучено", "$learnedPercent% learned"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                onToggleLearning?.let { toggle ->
                    Button(
                        onClick = toggle,
                        enabled = learningToggleEnabled,
                        modifier = Modifier.height(32.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (learningSelected) Color.White else Color.White.copy(alpha = 0.24f),
                            contentColor = if (learningSelected) MaterialTheme.colorScheme.primary else Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
                    ) { Text(tr(if (learningSelected) "Включено ✓" else "Включить", if (learningSelected) "Enabled ✓" else "Enable")) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = onLearn,
                        enabled = set.cardCount > 0 && learningSessionAvailable,
                        modifier = Modifier.height(32.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.24f), contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
                    ) { Text(tr("Учить", "Study")) }
                }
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
) {
    val learnedPercent = if (set.cardCount == 0) 0 else set.waitingCards * 100 / set.cardCount
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BackButton(onBack)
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
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth().testTag("set.delete"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Удалить словарь") }
        }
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

@Composable
private fun CardsPage(cards: List<HanziCard>, schedules: Map<Long, ru.kuzmin.hanzi.training.ScheduledCard>, now: Long, readOnly: Boolean, onBack: () -> Unit, onEdit: (HanziCard) -> Unit, onDelete: (HanziCard) -> Unit, onAdd: () -> Unit, onInfo: (HanziCard) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = cards.filter { listOf(it.hanzi, it.pinyin, it.translation, it.partOfSpeech).any { value -> value.contains(query, true) } }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        BackButton(onBack); Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Карточки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); if (!readOnly) TextButton(onClick = onAdd) { Text("+ Добавить") }
        }
        OutlinedTextField(query, { query = it }, label = { Text("Поиск") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(shown, key = { it.id }) { card ->
            val schedule = schedules[card.id]
            val statusColor = when {
                schedule?.status == CardStatus.REVIEW_WAITING && schedule.nextReviewAt > now -> Color(0xFF25986D)
                schedule?.status == CardStatus.MASTERED -> Color(0xFF25986D)
                schedule?.status == CardStatus.LEARNING || (schedule?.status == CardStatus.REVIEW_WAITING && schedule.nextReviewAt <= now) -> Color(0xFFE8AD2C)
                else -> MaterialTheme.colorScheme.surface
            }
            Card(Modifier.fillMaxWidth().then(if (!readOnly && !card.isSystem) Modifier.clickable { onEdit(card) } else Modifier), colors = CardDefaults.cardColors(containerColor = statusColor)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(displayHanzi(card.hanzi), fontSize = 30.sp, textAlign = TextAlign.Center, modifier = Modifier.width(74.dp)); Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(card.pinyin, fontWeight = FontWeight.Medium)
                        if (card.isSystem && !readOnly) Text("  ◆", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                    Text(card.translation, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (card.partOfSpeech.isNotBlank()) Text(card.partOfSpeech, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onInfo(card) }) { Text("ⓘ") }
                if (!readOnly) TextButton(onClick = { onDelete(card) }) { Text("Удалить") }
            }
        } } }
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
        else engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "card-info-${System.nanoTime()}")
    }
    val schedule = details.schedule
    val queueStatus = when (schedule.status) {
        CardStatus.NEW -> tr("Ещё не взята в ротацию", "Not yet in rotation")
        CardStatus.LEARNING -> tr("В процессе изучения", "Learning now")
        CardStatus.REVIEW_WAITING -> if (details.reviewDueInMillis > 0) {
            tr("В очереди на повторение; таймер: ${formatReviewInterval(details.reviewDueInMillis)}", "Waiting for review; timer: ${formatReviewIntervalEnglish(details.reviewDueInMillis)}")
        } else tr("В очереди на повторение; срок уже наступил", "Review is due")
        CardStatus.MASTERED -> tr("Освоена", "Mastered")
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
                        ?: if (stat.exerciseType.isBlank()) tr("Ранее записанные ответы", "Previously recorded answers") else stat.exerciseType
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
private fun PhrasesPage(
    setName: String,
    phrases: List<DictionaryPhrase>,
    learnedPhraseIds: Set<Long>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (DictionaryPhrase) -> Unit,
    onDelete: (DictionaryPhrase) -> Unit,
    onInfo: (DictionaryPhrase) -> Unit,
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
        if (shown.isEmpty()) {
            Text(
                if (phrases.isEmpty()) tr("Пока нет фраз. Добавьте предложение, диалог или небольшой текст и свяжите его с карточками словаря.", "There are no phrases yet. Add a sentence, dialogue, or short text and link it to dictionary cards.") else tr("Ничего не найдено.", "Nothing found."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.id }) { phrase ->
                    Card(Modifier.fillMaxWidth().then(if (readOnly) Modifier else Modifier.clickable { onEdit(phrase) })) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${phrase.textKey} · ${phrase.number}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(phrase.content, style = MaterialTheme.typography.titleMedium)
                            if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (phrase.translation.isNotBlank()) Text(phrase.translation)
                            if (phrase.id in learnedPhraseIds) Text(tr("Выучена", "Learned"), color = Color(0xFF25986D), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                            if (phrase.linkedHanzi.isNotEmpty()) Text(tr("Слова: ${phrase.linkedHanzi.joinToString(", ")}", "Words: ${phrase.linkedHanzi.joinToString(", ")}"), style = MaterialTheme.typography.bodySmall)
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
    correctAnswersRequired: Int = 3,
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
                    TextButton(onClick = { speech?.speak(phrase.content, TextToSpeech.QUEUE_FLUSH, null, "phrase-info-${phrase.id}") }, enabled = speech != null) { Text("🔊") }
                }
                if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, style = MaterialTheme.typography.titleMedium)
                if (phrase.translation.isNotBlank()) Text(phrase.translation)
                Text(tr("Текст: ${phrase.textKey} · ${phrase.number}", "Text: ${phrase.textKey} · ${phrase.number}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (phrase.construction.isNotBlank()) Text(tr("Конструкция: ${phrase.construction}", "Pattern: ${phrase.construction}"), style = MaterialTheme.typography.bodySmall)
                if (phrase.linkedHanzi.isNotEmpty()) Text(tr("Связанные слова: ${phrase.linkedHanzi.joinToString(", ")}", "Linked words: ${phrase.linkedHanzi.joinToString(", ")}"), style = MaterialTheme.typography.bodySmall)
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
private fun Training(
    cards: List<HanziCard>,
    scheduledCards: List<ru.kuzmin.hanzi.training.ScheduledCard>,
    firstHskLevel: Int,
    learningUserSetId: Long?,
    localTrainingSetId: Long?,
    localTrainingSetName: String?,
    localTrainingMode: LocalTrainingMode,
    phraseTrainingUserTextsOnly: Boolean,
    localTrainingPhrases: List<DictionaryPhrase>,
    localPhraseKnownCards: List<HanziCard>,
    schedulerConfig: SchedulerConfig,
    phraseCorrectAnswersRequired: Int,
    autoPronounce: Boolean,
    languageCode: String,
    db: HanziDatabase,
    clock: ru.kuzmin.hanzi.training.TrainingClock,
    onBack: () -> Unit,
    onPhraseTrainingCompleted: () -> Unit,
) {
    var states by remember(scheduledCards) { mutableStateOf(scheduledCards.associateBy { it.cardId }) }
    var type by remember { mutableStateOf(ExerciseType.HANZI_TO_TRANSLATION) }
    var activeIds by remember { mutableStateOf(emptyList<Long>()) }
    var round by remember { mutableStateOf(emptyList<Long>()) }
    var correctStreak by remember { mutableIntStateOf(0) }
    var attemptRevision by remember { mutableIntStateOf(0) }
    var deferredFailedExercises by remember { mutableStateOf(emptyMap<Long, ExerciseType>()) }
    var phraseQueue by remember(localTrainingSetId, localTrainingMode) { mutableStateOf(emptyList<PhraseQueueEntry>()) }
    var initialized by remember { mutableStateOf(false) }
    var isAdvancing by remember { mutableStateOf(false) }
    var advanceError by remember { mutableStateOf<String?>(null) }
    var showTrainingInfo by remember { mutableStateOf(false) }
    var showCardManagement by remember { mutableStateOf(false) }
    val scheduler = remember(schedulerConfig) { CardScheduler(schedulerConfig) }
    val localSetCardIds = remember(localTrainingSetId) {
        localTrainingSetId?.let(db::getSetCardIds).orEmpty()
    }
    val isLocalTraining = localTrainingSetId != null
    val isPhraseTraining = localTrainingMode != LocalTrainingMode.WORDS && localTrainingSetId != null
    val phraseTrainingCardIds = remember(cards, isPhraseTraining) { cards.mapTo(mutableSetOf()) { it.id } }
    // This exact set defines the session: excluded texts and phrases containing
    // still unseen words cannot block completion of a card in this session.
    val phraseTrainingAvailablePhraseIds = remember(isPhraseTraining, localTrainingPhrases, localPhraseKnownCards) {
        if (isPhraseTraining) localTrainingPhrases.asSequence()
            .filter { phraseCanBeRead(it, localPhraseKnownCards) }
            .mapTo(mutableSetOf()) { it.id }
        else emptySet()
    }
    val initialPhraseQueue = remember(isPhraseTraining, localTrainingPhrases, localPhraseKnownCards, cards) {
        if (!isPhraseTraining) emptyList() else localTrainingPhrases.asSequence()
            .filter { phraseCanBeRead(it, localPhraseKnownCards) }
            .mapNotNull { phrase ->
                cards.firstOrNull { it.id in phrase.linkedCardIds }?.let { card -> PhraseQueueEntry(phrase.id, card.id) }
            }
            .toList()
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val writingCharacters = remember { loadWritingCharacters(context).associateBy { it.hanzi } }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
    var speechUnavailable by remember { mutableStateOf(false) }
    val pendingWarmups = remember { ConcurrentHashMap<String, String>() }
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
                val hanzi = utteranceId?.let(pendingWarmups::remove)
                if (hanzi == null) {
                    if (utteranceId?.startsWith("hanzi-") == true) mainHandler.post { audioPlaybackPending = false }
                    return
                }
                // TTS invokes listeners on a background thread; Compose state
                // is changed through Android's main executor. At this point
                // the same word has been fully synthesized at zero volume, so
                // the audible request no longer loses an internal syllable.
                mainHandler.post {
                    textToSpeech?.takeIf { it === engine }?.speak(
                        hanzi,
                        TextToSpeech.QUEUE_ADD,
                        null,
                        "hanzi-$utteranceId",
                    )
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let(pendingWarmups::remove)
                mainHandler.post { audioPlaybackPending = false }
            }
        })
        onDispose {
            pendingWarmups.clear()
            engine?.stop()
            engine?.shutdown()
        }
    }
    LaunchedEffect(speechUnavailable) {
        if (speechUnavailable) soundEnabled = false
    }
    fun pronounce(hanzi: String) {
        // Every playback warms the *current* word first. This also covers a
        // long pause while the TTS engine has put its voice back to sleep.
        pendingWarmups.clear()
        val engine = textToSpeech
        if (engine != null) {
            audioPlaybackPending = true
            val utteranceId = "warmup-${System.nanoTime()}"
            pendingWarmups[utteranceId] = hanzi
            val silentParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0f)
            }
            engine.speak(hanzi, TextToSpeech.QUEUE_FLUSH, silentParams, utteranceId)
        }
    }
    fun selectedPhraseForTrainingCard(
        card: HanziCard,
        progress: Map<Pair<Long, Long>, PhraseTrainingProgress>,
    ): DictionaryPhrase? = linkedPhrases(card, localTrainingPhrases, ExerciseType.SENTENCE_ORDER)
        .filter { phraseCanBeRead(it, localPhraseKnownCards) }
        .minWithOrNull(compareBy<DictionaryPhrase> {
            val item = progress[card.id to it.id]
            if (item?.retryExerciseType != null) -1 else item?.exerciseCount ?: 0
        }.thenBy { progress[card.id to it.id]?.lastFailedAt?.unaryMinus() ?: 0L }.thenBy { it.id })

    /** One representative card per phrase makes the transient stack phrase-based. */
    fun buildPhraseRound(
        stack: Collection<ru.kuzmin.hanzi.training.ScheduledCard>,
        previousPhraseId: Long? = null,
    ): List<Long> {
        val progress = db.getPhraseTrainingProgress(checkNotNull(localTrainingSetId))
        val representatives = stack.mapNotNull { scheduled ->
            val card = cards.firstOrNull { it.id == scheduled.cardId } ?: return@mapNotNull null
            selectedPhraseForTrainingCard(card, progress)?.let { phrase -> phrase.id to card.id }
        }.groupBy({ it.first }, { it.second })
            .mapValues { (_, cardIds) -> cardIds.minOrNull() ?: return@mapValues 0L }
        return representatives.entries
            .sortedWith(compareBy<Map.Entry<Long, Long>> { if (it.key == previousPhraseId) 1 else 0 }.thenBy { it.key })
            .map { it.value }
    }
    fun buildAllowedStack(candidates: Collection<ru.kuzmin.hanzi.training.ScheduledCard>, now: Long): List<ru.kuzmin.hanzi.training.ScheduledCard> {
        if (isPhraseTraining) {
            return candidates.asSequence()
                .filter { it.cardId in phraseTrainingCardIds }
                .sortedBy { it.cardId }
                .take(schedulerConfig.workingStackSize)
                .toList()
        }
        if (isLocalTraining) {
            // The transient stack may introduce only words from its dictionary.
            // Due reviews remain common for the whole programme. Existing common
            // active cards are used solely as a last resort when this is not enough.
            val currentLocalIds = activeIds.toSet()
            val localDueReviews = candidates.filter {
                it.cardId in localSetCardIds && it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now
            }
            val sharedDueReviews = candidates.filter {
                it.cardId !in localSetCardIds && it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now
            }
            // A local session must clear ready repetitions before introducing
            // further words. This intentionally overrides the normal new/review
            // proportion while both queues contain due cards.
            if (localDueReviews.isNotEmpty() && sharedDueReviews.isNotEmpty()) {
                val reviewOnly = (localDueReviews + sharedDueReviews).distinctBy { it.cardId }
                return CardScheduler(schedulerConfig.copy(studyShare = 0.0)).buildWorkingStack(
                    reviewOnly,
                    now,
                    reviewCardPriority = localDueReviews.associate { it.cardId to 0 },
                )
            }
            val primary = candidates.filter { card ->
                card.cardId in localSetCardIds ||
                    card.status != CardStatus.LEARNING ||
                    card.cardId in currentLocalIds
            }
            val localReviewPriority = primary
                .filter { it.cardId in localSetCardIds && it.status == CardStatus.REVIEW_WAITING }
                .associate { it.cardId to 0 }
            val primaryStack = scheduler.buildWorkingStack(primary, now, reviewCardPriority = localReviewPriority)
            if (primaryStack.size >= schedulerConfig.workingStackSize) return primaryStack

            val fallbackActive = candidates.filter { card ->
                card.status == CardStatus.LEARNING && card.cardId !in primaryStack.map { it.cardId }.toSet()
            }
            return scheduler.buildWorkingStack(primaryStack + fallbackActive, now)
        }
        // The database query must be made once. Calling it from filter's predicate
        // repeated the same SQLite work for every card in the scheduler state.
        val allowedCardIds = db.getAvailableTrainingCardIds(firstHskLevel, learningUserSetId)
        val priorityByCardId = cards.mapIndexed { index, card -> card.id to index }.toMap()
        val cardById = cards.associateBy { it.id }
        fun sameNonBlank(left: String, right: String): Boolean = left.isNotBlank() && left.normalized() == right.normalized()
        return scheduler.buildWorkingStack(
            candidates.filter { it.cardId in allowedCardIds },
            now,
            priorityByCardId,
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
    }
    val contextPhrasePool = remember(languageCode, localTrainingSetId, isPhraseTraining, phraseTrainingUserTextsOnly, localTrainingPhrases) {
        if (isPhraseTraining) localTrainingPhrases else db.getAllPhrases(languageCode)
    }

    LaunchedEffect(Unit) {
        if (isPhraseTraining) phraseQueue = initialPhraseQueue
        val previewContextExercises = CONTEXT_EXERCISES_DEBUG_MODE && contextPhrasePool.isNotEmpty()
        val saved = if (isLocalTraining) null else db.getTrainingSession()
        if (saved != null && saved.roundCardIds.any { id -> cards.any { it.id == id } }) {
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            states = states + stack.associateBy { it.cardId }
            db.saveScheduledCards(stack)
            activeIds = stack.map { it.cardId }
            round = saved.roundCardIds.filter { id -> id in activeIds }
            if (round.isEmpty()) round = scheduler.nextRound(activeIds, null, Random(0))
            correctStreak = saved.correctStreak
            val savedCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) localPhraseKnownCards else db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode)
            val availableContext = availableContextExercises(savedCard, contextPhrasePool, knownPhraseCards)
            type = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (previewContextExercises) {
                nextContextExerciseType(null, savedCard, contextPhrasePool, knownPhraseCards)
                    ?: exerciseTypeFor(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isContextExercise() && saved.exerciseType !in availableContext) {
                exerciseTypeFor(savedCard, cards, null, audioExercisesEnabled = soundEnabled && textToSpeech != null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isAudioExercise() && !(soundEnabled && textToSpeech != null)) {
                exerciseTypeFor(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType == ExerciseType.HANZI_TO_TONES &&
                (savedCard == null || !canBuildToneExercise(savedCard.pinyin))) {
                exerciseTypeFor(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else {
                saved.exerciseType
            }
        } else {
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            states = states + stack.associateBy { it.cardId }
            db.saveScheduledCards(stack)
            activeIds = stack.map { it.cardId }
            round = if (isPhraseTraining) buildPhraseRound(stack) else scheduler.nextRound(activeIds, null, Random(0))
            val startingCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) localPhraseKnownCards else db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode)
            val availableContext = availableContextExercises(startingCard, contextPhrasePool, knownPhraseCards)
            val startingType = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (previewContextExercises) {
                nextContextExerciseType(null, startingCard, contextPhrasePool, knownPhraseCards)
                    ?: exerciseTypeFor(startingCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else exerciseTypeFor(
                startingCard, cards, null,
                audioExercisesEnabled = soundEnabled && textToSpeech != null,
                writableHanzi = writingCharacters.keys,
                contextExercises = availableContext,
            )
            type = startingType
            if (!isLocalTraining) db.saveTrainingSession(TrainingSession(startingType, round, correctStreak))
        }
        initialized = true
    }

    if (!initialized) return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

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
                if (isPhraseTraining && cards.isEmpty()) "В этом словаре пока нет карточек со связанными фразами."
                else if (cards.isEmpty()) "Для выбранного уровня пока нет карточек."
                else "Все активные карточки ожидают следующего повторения.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // The answers must stay unchanged after a choice triggers recomposition.
    val sameSetCards = remember(currentId, languageCode) { db.getCardsFromSameSet(currentId, languageCode) }
    val rotationCards = cards.filter { it.id in activeIds }
    val phrasePool = contextPhrasePool
    val knownPhraseCards = remember(firstHskLevel, activeIds, states, languageCode, isPhraseTraining, cards, localPhraseKnownCards) {
        if (isPhraseTraining) localPhraseKnownCards else db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode)
    }
    val contextExercisePreview = CONTEXT_EXERCISES_DEBUG_MODE && phrasePool.isNotEmpty()
    val phrasePresentationCounts = remember(currentId, type) { db.getPhrasePresentationCounts() }
    var phraseOrderProgressRevision by remember { mutableIntStateOf(0) }
    val phraseOrderStreaks = remember(phraseOrderProgressRevision) { db.getSentenceOrderStreaks() }
    var phraseLearningProgressRevision by remember { mutableIntStateOf(0) }
    val phraseLearningStreaks = remember(phraseLearningProgressRevision) { db.getPhraseLearningStreaks() }
    var phraseTrainingProgressRevision by remember { mutableIntStateOf(0) }
    val phraseTrainingProgress = remember(phraseTrainingProgressRevision, localTrainingSetId) {
        localTrainingSetId?.let(db::getPhraseTrainingProgress).orEmpty()
    }
    val phraseTrainingPhrase = if (isPhraseTraining) phraseQueue.firstOrNull()?.let { entry ->
        phrasePool.firstOrNull { it.id == entry.phraseId }
    } else null
    fun advancePhraseQueue(queue: List<PhraseQueueEntry>, correct: Boolean): List<PhraseQueueEntry> {
        val current = queue.firstOrNull() ?: return emptyList()
        val tail = queue.drop(1)
        return when (localTrainingMode) {
            LocalTrainingMode.PHRASES -> if (correct) tail else {
                val alreadyQueued = tail.any { it.phraseId == current.phraseId }
                listOf(current) + tail + if (alreadyQueued) emptyList() else listOf(current)
            }
            LocalTrainingMode.NEW_PHRASES -> {
                val afterAnswer = if (correct) (phraseLearningStreaks[current.phraseId] ?: 0) + 1 else 0
                if (correct && afterAnswer >= phraseCorrectAnswersRequired) tail
                else if (correct) tail + current
                else listOf(current) + tail
            }
            LocalTrainingMode.WORDS -> tail
        }
    }
    // Sound is a presentation setting, not part of a task.  Including it here
    // regenerated random distractors every time the top sound button changed.
    val question = remember(currentId, type, cards, activeIds, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks, phraseTrainingPhrase, isPhraseTraining) {
        if (isPhraseTraining && phraseTrainingPhrase != null) {
            makeContextQuestion(currentCard, ExerciseType.SENTENCE_ORDER, listOf(phraseTrainingPhrase), knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks)
        } else makeQuestion(currentCard, rotationCards, sameSetCards, cards, type, soundEnabled && textToSpeech != null, writingCharacters.keys, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks) { hanzi ->
            db.getWritingProgress(currentId ?: 0L, hanzi).requiredTailStrokes
        }
    }
    // A phrase may disappear from a local training pool while a question is
    // already on screen (for example after its learned status changes). Do not
    // retain an impossible context-exercise type across recomposition.
    LaunchedEffect(currentId, type, question.type) {
        if (type != question.type) type = question.type
    }
    val schedule = states[currentId]
    var selected by remember(currentId, type, attemptRevision) { mutableStateOf<String?>(null) }
    var writingCorrectCredit by remember(currentId, type, attemptRevision) { mutableIntStateOf(0) }
    var orderedTokens by remember(currentId, type, attemptRevision) { mutableStateOf(emptyList<String>()) }
    val isCorrect = selected == question.correctAnswer
    val remainingPhraseExercises = if (!isPhraseTraining) {
        0
    } else {
        val projectedQueue = if (selected == null) phraseQueue else advancePhraseQueue(phraseQueue, isCorrect)
        if (localTrainingMode == LocalTrainingMode.NEW_PHRASES) {
            val answeredPhraseId = phraseQueue.firstOrNull()?.phraseId
            projectedQueue
                .distinctBy { it.phraseId }
                .sumOf { entry ->
                    val streak = when {
                        selected != null && entry.phraseId == answeredPhraseId ->
                            if (isCorrect) (phraseLearningStreaks[entry.phraseId] ?: 0) + 1 else 0
                        else -> phraseLearningStreaks[entry.phraseId] ?: 0
                    }
                    (phraseCorrectAnswersRequired - streak).coerceAtLeast(0)
                }
        } else projectedQueue.size
    }
    val storedPhraseCorrect = question.phrase?.id?.let { phraseLearningStreaks[it] ?: 0 } ?: 0
    // Recording happens after the learner proceeds to the next question. Show
    // the pending result immediately after tapping "Check" as well.
    val displayedPhraseCorrect = if (question.type.isContextExercise() && selected != null) {
        if (isCorrect) storedPhraseCorrect + 1 else 0
    } else storedPhraseCorrect
    val displayedCycleCorrect = when {
        selected == null -> schedule?.cycleCorrect ?: 0
        isCorrect -> (schedule?.cycleCorrect ?: 0) + 1
        else -> 0
    }
    val scrollState = rememberScrollState()
    if (showTrainingInfo) {
        val storedDetails = db.getCardLearningDetails(currentCard.id)
        val currentSchedule = states[currentCard.id]
        val pendingDetails = if (
            !isPhraseTraining && selected != null && question.type != ExerciseType.WRITE_HANZI &&
            currentSchedule?.status == CardStatus.LEARNING
        ) {
            val projected = scheduler.answer(currentSchedule, isCorrect, clock.nowMillis())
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
        dismiss = { showTrainingInfo = false },
        )
    }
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
                    db.saveScheduledCards(listOf(changed))
                    val stack = buildAllowedStack(nextStates.values, now)
                    nextStates = nextStates + stack.associateBy { it.cardId }
                    db.saveScheduledCards(stack)
                    val nextActiveIds = stack.map { it.cardId }
                    val remaining = roundBeforeChange.drop(1).filter { it in nextActiveIds }
                    val nextRound = if (remaining.isNotEmpty()) remaining else {
                        scheduler.nextRound(nextActiveIds, cardId, Random(System.nanoTime()))
                    }
                    val nextCard = nextRound.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
                    val deferredAfterChange = deferredBeforeChange - cardId
                    val availableContext = availableContextExercises(
                        nextCard,
                        phrasePool,
                        db.getKnownPhraseCards(firstHskLevel, nextActiveIds.toSet(), languageCode),
                    )
                    val nextType = if (contextExercisePreview) {
                        nextContextExerciseType(typeBeforeChange, nextCard, phrasePool, db.getKnownPhraseCards(firstHskLevel, nextActiveIds.toSet(), languageCode))
                            ?: exerciseTypeFor(nextCard, cards, typeBeforeChange, audioExercisesEnabled, writingCharacters.keys, availableContext)
                    } else {
                        exerciseTypeFor(nextCard, cards, typeBeforeChange, audioExercisesEnabled, writingCharacters.keys, availableContext)
                    }
                    if (!isLocalTraining) db.saveTrainingSession(TrainingSession(nextType, nextRound, correctStreak))
                    TrainingAdvance(nextStates, nextActiveIds, nextRound, nextType, correctStreak, deferredAfterChange)
                }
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
    LaunchedEffect(currentId, type, question.writingPromptSource, soundEnabled, textToSpeech) {
        if ((type.isAudioExercise() || question.writingPromptSource == WritingPromptSource.AUDIO) && soundEnabled && textToSpeech != null) pronounce(question.card.hanzi)
    }
    LaunchedEffect(currentId, selected, soundEnabled, textToSpeech) {
        if (selected != null && soundEnabled && textToSpeech != null) {
            // In sentence assembly, the feedback is the completed sentence.
            // Pronouncing only the target card here would interrupt the user
            // just when they need to hear the phrase as a whole.
            pronounce(
                if (type == ExerciseType.SENTENCE_ORDER) question.phrase?.content ?: question.card.hanzi
                else question.card.hanzi,
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(20.dp)) {
        val viewportHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
            // This inner column occupies at least the viewport. SpaceBetween keeps
            // the answers and the next-card button in a stable bottom position;
            // it simply grows and becomes scrollable on smaller screens.
            Column(
                Modifier.fillMaxWidth().heightIn(min = viewportHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(
                "$displayedCycleCorrect. ",
                modifier = Modifier.padding(start = 10.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (question.type.isContextExercise()) Text(
                "$displayedPhraseCorrect. ",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (isPhraseTraining) Text(
                tr("Осталось: $remainingPhraseExercises", "Left: $remainingPhraseExercises"),
                modifier = Modifier.padding(start = 0.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    soundEnabled = if (soundEnabled) false else textToSpeech != null
                    if (!soundEnabled && selected == null && type.isAudioExercise()) {
                        type = exerciseTypeFor(currentCard, cards, type, audioExercisesEnabled = false, writableHanzi = writingCharacters.keys)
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
            Spacer(Modifier.width(8.dp))
            Box {
                Button(
                    onClick = {
                        showCardManagement = !showCardManagement
                        showTrainingInfo = false
                    },
                    modifier = Modifier.size(34.dp),
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4C9EEB), contentColor = Color.White),
                ) { Text("⚙", fontSize = 16.sp) }
                DropdownMenu(expanded = showCardManagement, onDismissRequest = { showCardManagement = false }) {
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
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { showTrainingInfo = true; showCardManagement = false },
                modifier = Modifier.size(34.dp),
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4C9EEB), contentColor = Color.White),
            ) { Text("i", fontWeight = FontWeight.Bold) }
        }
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
            if (type != ExerciseType.SENTENCE_ORDER && question.phrase?.content?.contains(question.correctAnswer) == false) {
                Text(question.phrase.content, fontSize = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Text(
                displayHanzi(if (type == ExerciseType.SENTENCE_ORDER) question.phrase?.translation ?: question.question else question.question),
                fontSize = if (question.phrase != null) 22.sp else if (type.hanziIsQuestion()) 76.sp else 34.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (selected != null) {
            Spacer(Modifier.height(14.dp))
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(displayHanzi(question.card.hanzi), fontSize = 28.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { pronounce(question.card.hanzi) }, enabled = soundEnabled) { Text("🔊 Повторить") }
                    }
                    Text(question.card.pinyin, fontWeight = FontWeight.Medium)
                    Text(question.card.translation)
                    if (question.card.note.isNotBlank()) {
                        Text(question.card.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    question.phrase?.let { phrase ->
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Фраза", "Phrase"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { pronounce(phrase.content) }, enabled = soundEnabled && textToSpeech != null) {
                                Text(tr("🔊 Повторить предложение", "🔊 Repeat sentence"))
                            }
                        }
                        Text(phrase.content)
                        if (phrase.pinyin.isNotBlank()) Text(phrase.pinyin, style = MaterialTheme.typography.bodySmall)
                        if (phrase.translation.isNotBlank()) Text(phrase.translation, style = MaterialTheme.typography.bodySmall)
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
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (type == ExerciseType.WRITE_HANZI) {
            question.writingHanzi?.let(writingCharacters::get)?.let { writingCharacter -> key(currentId, type) {
                WritingAnswerField(
                    character = writingCharacter,
                    requiredTailStrokes = question.writingRequiredTailStrokes,
                    modifier = Modifier.fillMaxWidth(),
                    onCompleted = { credit ->
                        writingCorrectCredit = credit
                        selected = if (credit > 0) question.correctAnswer else "__writing_failed__"
                    },
                )
            } }
        } else if (type == ExerciseType.SENTENCE_ORDER) {
            val distractorCount = (question.orderingTokens.size - question.orderingAnswerSize).coerceAtLeast(0)
            val orderingInstruction = if (distractorCount == 0) {
                tr("Нажимайте фрагменты по порядку", "Tap the fragments in order")
            } else {
                tr(
                    "Нажимайте фрагменты по порядку ($distractorCount ${if (distractorCount == 1) "лишний" else "лишних"} ${pluralNoun(distractorCount, "фрагмент", "фрагмента", "фрагментов", "extra fragment", "extra fragments")})",
                    "Tap the fragments in order ($distractorCount extra)",
                )
            }
            BasicText(
                text = when {
                    orderedTokens.isEmpty() -> AnnotatedString(orderingInstruction)
                    selected != null -> sentenceOrderAnswerText(orderedTokens)
                    else -> AnnotatedString(orderedTokens.joinToString(separator = "") { it.substringAfter('|') })
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                question.orderingTokens.forEach { token ->
                    // Keep chosen fragments in their original position so the
                    // learner can see what has already been used.  They become
                    // inactive until Clear restores the complete token set.
                    OutlinedButton(
                        onClick = { orderedTokens = orderedTokens + token },
                        enabled = token !in orderedTokens && selected == null,
                    ) {
                        Text(token.substringAfter('|'), fontSize = 20.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { orderedTokens = emptyList() },
                    enabled = orderedTokens.isNotEmpty() && selected == null,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Очистить", "Clear")) }
                Button(
                    onClick = {
                        selected = if (orderedTokens.joinToString(separator = "") { it.substringAfter('|') } == question.correctAnswer) {
                            question.correctAnswer
                        } else {
                            "__sentence_order_failed__"
                        }
                    },
                    enabled = orderedTokens.size == question.orderingAnswerSize && selected == null,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Проверить", "Check")) }
            }
        } else question.options.forEachIndexed { index, answer ->
            val color = when {
                selected == null -> MaterialTheme.colorScheme.surfaceVariant
                answer == question.correctAnswer -> Color(0xFFB9E7C3)
                answer == selected -> Color(0xFFFFC1C1)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            ElevatedButton(
                onClick = { if (selected == null) selected = answer },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .testTag(if (answer == question.correctAnswer) "training.answer.correct" else "training.answer.$index"),
                colors = ButtonDefaults.elevatedButtonColors(containerColor = color),
            ) {
                Text(displayHanzi(answer), fontSize = if (answer.any { it in '\u3400'..'\u9fff' }) 28.sp else 18.sp, modifier = Modifier.weight(1f))
                if (selected != null && answer == question.correctAnswer) Text("✓", color = Color(0xFF18733B), fontWeight = FontWeight.Bold)
                else if (answer == selected) Text("✕", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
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
                    type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1 -> tr("По образцу — без зачёта", "Traced — not scored")
                    isCorrect -> tr("Верно", "Correct")
                    else -> tr("Не верно", "Incorrect")
                },
                color = if (isCorrect) Color(0xFF18733B) else if (type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
        }
        Button(
            onClick = {
                if (isAdvancing) return@Button
                val ok = selected == question.correctAnswer
                val correctCredit = if (type == ExerciseType.WRITE_HANZI && ok) writingCorrectCredit else 1
                val neutralWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1
                val skippedWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -2
                val requiresImmediateRetry = !ok && !neutralWriting && !skippedWriting
                val now = clock.nowMillis()
                val stateBeforeAnswer = states
                val activeIdsBeforeAnswer = activeIds
                val roundBeforeAnswer = round
                val streakBeforeAnswer = correctStreak
                val typeBeforeAnswer = type
                val deferredBeforeAnswer = deferredFailedExercises
                val audioExercisesEnabled = soundEnabled && textToSpeech != null
                val answeredCard = question.card
                isAdvancing = true
                advanceError = null
                scope.launch {
                    try {
                        val advance = withContext(Dispatchers.IO) {
                            val phraseModeAnswer = isPhraseTraining && question.phrase != null
                            val sharedContextPhraseCredit = !phraseModeAnswer && ok &&
                                typeBeforeAnswer.isContextExercise() && question.phrase != null
                            if (phraseModeAnswer) {
                                val phrase = checkNotNull(question.phrase)
                                val phraseId = phrase.id
                                db.recordPhraseAnswer(phraseId, ok)
                                db.recordSentenceOrderAnswer(phraseId, ok)
                                // A successful phrase exercise is evidence for every word in
                                // the phrase, exactly as it is in the ordinary card sessions.
                                // An error in a dedicated phrase session resets only the phrase
                                // streak: it must not penalise any word card.
                                val updatedStates = if (ok) {
                                    val linkedCardIds = phrase.linkedCardIds.distinct()
                                    val storedStates = db.getScheduledCardsByIds(linkedCardIds).associateBy { it.cardId }
                                    val updatedCards = linkedCardIds.mapNotNull { cardId ->
                                        val previous = stateBeforeAnswer[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        when {
                                            previous.status == CardStatus.MASTERED -> previous
                                            previous.status == CardStatus.REVIEW_WAITING && previous.nextReviewAt > now -> previous
                                            else -> scheduler.answer(scheduler.beginCycle(previous), true, now)
                                        }
                                    }
                                    db.saveScheduledCards(updatedCards)
                                    linkedCardIds.forEach { cardId ->
                                        db.recordAnswer(cardId, true, correctCredit, typeBeforeAnswer.name)
                                    }
                                    stateBeforeAnswer + updatedCards.associateBy { it.cardId }
                                } else stateBeforeAnswer
                                val nextQueue = advancePhraseQueue(phraseQueue, ok)
                                return@withContext TrainingAdvance(
                                    states = updatedStates,
                                    activeIds = activeIdsBeforeAnswer,
                                    round = nextQueue.map { it.cardId },
                                    exerciseType = ExerciseType.SENTENCE_ORDER,
                                    correctStreak = streakBeforeAnswer,
                                    deferredFailedExercises = deferredBeforeAnswer,
                                    phraseQueue = nextQueue,
                                )
                            }
                            var phraseUpdatedCards = emptyList<ru.kuzmin.hanzi.training.ScheduledCard>()
                            var phraseCreditedCardIds = emptyList<Long>()
                            var sharedContextUpdatedCards = emptyList<ru.kuzmin.hanzi.training.ScheduledCard>()
                            var sharedContextCreditedCardIds = emptyList<Long>()
                            val updated = when {
                                neutralWriting -> stateBeforeAnswer.getValue(answeredCard.id)
                                phraseModeAnswer -> {
                                    val phrase = checkNotNull(question.phrase)
                                    // Solving a sentence is evidence for every word occurring in it.
                                    // Its phrase-specific success is needed only for the words in the
                                    // selected dictionary; every linked word receives the ordinary
                                    // scheduler and statistics credit.
                                    phraseCreditedCardIds = if (ok) phrase.linkedCardIds.distinct() else listOf(answeredCard.id)
                                    // The streak belongs to the phrase, not to its representative
                                    // card. An error must therefore reset it for every linked card
                                    // in this dictionary as well.
                                    val phraseProgressCardIds = phrase.linkedCardIds
                                        .filter { it in phraseTrainingCardIds }
                                        .distinct()
                                    phraseProgressCardIds.forEach { cardId ->
                                        db.recordPhraseTrainingAnswer(cardId, phrase.id, typeBeforeAnswer, ok)
                                    }
                                    val storedStates = db.getScheduledCardsByIds(phraseCreditedCardIds).associateBy { it.cardId }
                                    phraseUpdatedCards = phraseCreditedCardIds.mapNotNull { cardId ->
                                        val previous = stateBeforeAnswer[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        when {
                                            previous.status == CardStatus.MASTERED -> previous
                                            previous.status == CardStatus.REVIEW_WAITING && previous.nextReviewAt > now -> previous
                                            ok -> scheduler.answer(scheduler.beginCycle(previous), true, now)
                                            cardId == answeredCard.id -> scheduler.answer(scheduler.beginCycle(previous), false, now)
                                            else -> previous
                                        }
                                    }
                                    phraseUpdatedCards.firstOrNull { it.cardId == answeredCard.id }
                                        ?: stateBeforeAnswer.getValue(answeredCard.id)
                                }
                                sharedContextPhraseCredit -> {
                                    sharedContextCreditedCardIds = checkNotNull(question.phrase).linkedCardIds.distinct()
                                    val storedStates = db.getScheduledCardsByIds(sharedContextCreditedCardIds).associateBy { it.cardId }
                                    sharedContextUpdatedCards = sharedContextCreditedCardIds.mapNotNull { cardId ->
                                        val previous = stateBeforeAnswer[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        if (previous.status == CardStatus.MASTERED) previous
                                        else scheduler.answer(scheduler.beginCycle(previous), true, now)
                                    }
                                    sharedContextUpdatedCards.firstOrNull { it.cardId == answeredCard.id }
                                        ?: stateBeforeAnswer.getValue(answeredCard.id)
                                }
                                else -> scheduler.answer(stateBeforeAnswer.getValue(answeredCard.id), ok, now, correctCredit)
                            }
                            var nextStates = if (phraseModeAnswer) {
                                stateBeforeAnswer + phraseUpdatedCards.associateBy { it.cardId }
                            } else if (sharedContextPhraseCredit) {
                                stateBeforeAnswer + sharedContextUpdatedCards.associateBy { it.cardId }
                            } else stateBeforeAnswer + (updated.cardId to updated)
                            if (!neutralWriting) {
                                db.saveScheduledCards(
                                    when {
                                        phraseModeAnswer -> phraseUpdatedCards
                                        sharedContextPhraseCredit -> sharedContextUpdatedCards
                                        else -> listOf(updated)
                                    },
                                )
                                if (phraseModeAnswer) {
                                    phraseCreditedCardIds.forEach { cardId ->
                                        db.recordAnswer(cardId, ok, correctCredit, typeBeforeAnswer.name)
                                    }
                                } else if (sharedContextPhraseCredit) {
                                    sharedContextCreditedCardIds.forEach { cardId ->
                                        db.recordAnswer(cardId, true, correctCredit, typeBeforeAnswer.name)
                                    }
                                } else db.recordAnswer(answeredCard.id, ok, correctCredit, typeBeforeAnswer.name)
                                if (typeBeforeAnswer.isContextExercise()) question.phrase?.id?.let { phraseId ->
                                    db.recordPhraseAnswer(phraseId, ok)
                                    if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) db.recordSentenceOrderAnswer(phraseId, ok)
                                }
                                if (typeBeforeAnswer == ExerciseType.WRITE_HANZI) {
                                    val written = question.writingHanzi
                                    val strokeCount = written?.let { writingCharacters[it]?.strokes?.size } ?: 0
                                    if (written != null && strokeCount > 0) {
                                        db.recordWritingResult(answeredCard.id, written, strokeCount, ok)
                                    }
                                }
                            }

                            // A correct phrase answer can change both its completion state and
                            // which phrase is least practised for the remaining cards. Rebuild
                            // the phrase-based stack after every non-retry answer.
                            val rebuildPhraseStack = phraseModeAnswer && !requiresImmediateRetry
                            val sharedActiveCardFinished = sharedContextPhraseCredit &&
                                sharedContextUpdatedCards.any { it.cardId in activeIdsBeforeAnswer && it.status != CardStatus.LEARNING }
                            var phraseRoundAfterAnswer: List<Long>? = null
                            val nextActiveIds = if (updated.status != CardStatus.LEARNING || rebuildPhraseStack || sharedActiveCardFinished) {
                                val stack = buildAllowedStack(nextStates.values, now)
                                nextStates = nextStates + stack.associateBy { it.cardId }
                                db.saveScheduledCards(stack)
                                if (phraseModeAnswer && !requiresImmediateRetry) {
                                    phraseRoundAfterAnswer = buildPhraseRound(stack, question.phrase?.id)
                                }
                                stack.map { it.cardId }
                            } else {
                                activeIdsBeforeAnswer
                            }

                            val remaining = roundBeforeAnswer.drop(1).filter { it in nextActiveIds }
                            val baseNextRound = if (requiresImmediateRetry) {
                                listOf(answeredCard.id) + remaining
                            } else if (phraseModeAnswer) {
                                val refreshedPhraseRound = phraseRoundAfterAnswer ?: buildPhraseRound(
                                    nextActiveIds.mapNotNull { nextStates[it] }, question.phrase?.id,
                                )
                                // Keep the current phrase queue intact.  The phrase just
                                // answered is absent from [remaining], so its representative
                                // is appended only after every still-waiting phrase.
                                val retainedIds = remaining.toSet()
                                remaining + refreshedPhraseRound.filter { it !in retainedIds }
                            } else if (remaining.isNotEmpty()) {
                                remaining
                            } else {
                                scheduler.nextRound(nextActiveIds, answeredCard.id, Random(System.nanoTime()))
                            }
                            // A wrong answer deliberately repeats the same phrase immediately.
                            val nextRound = baseNextRound
                            val nextStreak = if (neutralWriting) streakBeforeAnswer else if (ok) streakBeforeAnswer + correctCredit else 0
                            val nextCard = nextRound.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
                            val deferredAfterAnswer = deferredBeforeAnswer.toMutableMap()
                            if (requiresImmediateRetry) deferredAfterAnswer[answeredCard.id] = typeBeforeAnswer
                            val deferredType = if (requiresImmediateRetry) null else nextCard?.let { deferredAfterAnswer.remove(it.id) }
                            val availableContext = availableContextExercises(
                                nextCard,
                                phrasePool,
                                db.getKnownPhraseCards(firstHskLevel, nextActiveIds.toSet(), languageCode),
                            )
                            val nextType = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (contextExercisePreview) {
                                nextContextExerciseType(typeBeforeAnswer, nextCard, phrasePool, db.getKnownPhraseCards(firstHskLevel, nextActiveIds.toSet(), languageCode))
                                    ?: exerciseTypeFor(nextCard, cards, typeBeforeAnswer, audioExercisesEnabled, writingCharacters.keys, availableContext)
                            } else {
                                deferredType ?: exerciseTypeFor(nextCard, cards, typeBeforeAnswer, audioExercisesEnabled, writingCharacters.keys, availableContext)
                            }
                            if (!isLocalTraining) db.saveTrainingSession(TrainingSession(nextType, nextRound, nextStreak))
                            TrainingAdvance(nextStates, nextActiveIds, nextRound, nextType, nextStreak, deferredAfterAnswer)
                        }
                        states = advance.states
                        activeIds = advance.activeIds
                        round = advance.round
                        type = advance.exerciseType
                        correctStreak = advance.correctStreak
                        deferredFailedExercises = advance.deferredFailedExercises
                        advance.phraseQueue?.let { phraseQueue = it }
                        if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) phraseOrderProgressRevision++
                        if (typeBeforeAnswer.isContextExercise()) phraseLearningProgressRevision++
                        if (isPhraseTraining) phraseTrainingProgressRevision++
                        attemptRevision++
                    } catch (error: Exception) {
                        Log.e("HanziTraining", "Could not advance training queue", error)
                        advanceError = "Не удалось подготовить следующую карточку. Попробуйте ещё раз."
                    } finally {
                        isAdvancing = false
                    }
                }
            },
            enabled = selected != null && !isAdvancing && !(soundEnabled && audioPlaybackPending),
            modifier = Modifier.fillMaxWidth().testTag("training.next"),
        ) { Text("Следующая карточка") }
                }
            }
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

private fun makeQuestion(
    card: HanziCard,
    rotationCards: List<HanziCard>,
    sameSetCards: List<HanziCard>,
    allTrainingCards: List<HanziCard>,
    type: ExerciseType,
    writingAudioEnabled: Boolean = false,
    writableHanzi: Set<String> = emptySet(),
    phrasePool: List<DictionaryPhrase> = emptyList(),
    knownPhraseCards: List<HanziCard> = emptyList(),
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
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
            phrasePresentationCounts, phraseOrderStreaks, writingRequiredTailFor,
        )
    }
    if (type == ExerciseType.HANZI_TO_TONES) {
        return TrainingQuestion(card, type, card.hanzi, card.pinyin, toneOptions(card.pinyin))
    }
    if (type == ExerciseType.WRITE_HANZI) {
        val characters: List<String> = card.hanzi.map(Char::toString).filter(writableHanzi::contains)
        val writingHanzi = characters.random()
        val writingIndex = card.hanzi.indexOf(writingHanzi)
        val source = buildList {
            add(WritingPromptSource.PINYIN)
            add(WritingPromptSource.TRANSLATION)
            if (writingAudioEnabled) add(WritingPromptSource.AUDIO)
        }.random()
        val question = when (source) {
            WritingPromptSource.PINYIN -> card.pinyin
            WritingPromptSource.TRANSLATION -> card.translation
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
    val answer: (HanziCard) -> String = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION -> { current -> current.translation }
        ExerciseType.HANZI_TO_PINYIN -> { current -> current.pinyin }
        ExerciseType.HANZI_TO_TONES -> { current -> current.pinyin }
        ExerciseType.TRANSLATION_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.PINYIN_TO_TRANSLATION -> { current -> current.translation }
        ExerciseType.TRANSLATION_TO_PINYIN -> { current -> current.pinyin }
        ExerciseType.AUDIO_TO_HANZI -> { current -> current.hanzi }
        ExerciseType.AUDIO_TO_TRANSLATION -> { current -> current.translation }
        ExerciseType.WRITE_HANZI -> { current -> current.hanzi }
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR -> { current -> current.translation }
    }
    val correct = answer(card)
    val targetHanziCount = hanziCharacterCount(card.hanzi)
    val targetPinyinSyllableCount = pinyinSyllableCount(card.pinyin)
    val selectedDistractors = mutableListOf<String>()
    val answerUsesHanzi = type in setOf(
        ExerciseType.TRANSLATION_TO_HANZI,
        ExerciseType.PINYIN_TO_HANZI,
        ExerciseType.AUDIO_TO_HANZI,
    )
    val answerUsesPinyin = type in setOf(
        ExerciseType.HANZI_TO_PINYIN,
        ExerciseType.TRANSLATION_TO_PINYIN,
    )
    fun takeFrom(source: List<HanziCard>, count: Int, accept: (HanziCard) -> Boolean) {
        source.asSequence()
            .filter { it.id != card.id }
            .filter(accept)
            .map(answer)
            .filter { it != correct && it !in selectedDistractors }
            .distinct()
            .toList()
            .shuffled()
            .take(count)
            .forEach(selectedDistractors::add)
    }
    val sameLength: (HanziCard) -> Boolean = { candidate ->
        when {
            answerUsesHanzi ->
                hanziCharacterCount(candidate.hanzi) == targetHanziCount &&
                    (type !in setOf(ExerciseType.PINYIN_TO_HANZI, ExerciseType.AUDIO_TO_HANZI) ||
                        pinyinSyllableCount(candidate.pinyin) == targetPinyinSyllableCount)
            // Pinyin in the corpus is sometimes written without spaces, so
            // its whitespace count is not a reliable syllable count. The
            // number of Hanzi is stable and also prevents a one-character
            // prompt from receiving multi-syllable word distractors.
            answerUsesPinyin -> hanziCharacterCount(candidate.hanzi) == targetHanziCount
            else -> true
        }
    }
    val shorter: (HanziCard) -> Boolean = { candidate ->
        when {
            answerUsesHanzi ->
                hanziCharacterCount(candidate.hanzi) < targetHanziCount &&
                    (type !in setOf(ExerciseType.PINYIN_TO_HANZI, ExerciseType.AUDIO_TO_HANZI) ||
                        pinyinSyllableCount(candidate.pinyin) <= targetPinyinSyllableCount)
            answerUsesPinyin -> hanziCharacterCount(candidate.hanzi) < targetHanziCount
            else -> false
        }
    }
    // Prefer two current-rotation and two same-dictionary distractors. For
    // pinyin and hanzi answers, equal length avoids giving away the answer.
    takeFrom(rotationCards, 2, sameLength)
    takeFrom(sameSetCards, 2, sameLength)
    takeFrom(allTrainingCards, 4 - selectedDistractors.size, sameLength)
    // If that exact shape is rare, shorter options are less revealing than
    // longer ones and remain close enough to the correct answer.
    if (answerUsesHanzi || answerUsesPinyin) {
        takeFrom(rotationCards, 4 - selectedDistractors.size, shorter)
        takeFrom(sameSetCards, 4 - selectedDistractors.size, shorter)
        takeFrom(allTrainingCards, 4 - selectedDistractors.size, shorter)
    }
    // A very small custom dictionary can still lack four distinct variants.
    // For pinyin/Hanzi answers, fewer options are preferable to giving away
    // the answer through a different word length.
    if (!answerUsesHanzi && !answerUsesPinyin) {
        takeFrom(allTrainingCards, 4 - selectedDistractors.size) { true }
    }
    val options = (selectedDistractors + correct).shuffled()
    val question = when (type) {
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES -> card.hanzi
        ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN -> card.translation
        ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> card.pinyin
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION -> ""
        ExerciseType.WRITE_HANZI -> ""
        ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_MATCH,
        ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
        ExerciseType.SENTENCE_ERROR -> ""
    }
    return TrainingQuestion(card, type, question, correct, options)
}

private fun ExerciseType.isContextExercise() = this in contextExerciseTypes

private val contextExerciseTypes = listOf(
    ExerciseType.SENTENCE_GAP,
    ExerciseType.SENTENCE_ORDER,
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
    knownPhraseCards: List<HanziCard>,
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
        (exerciseType == null || exerciseType == ExerciseType.SENTENCE_ORDER || (exerciseType in phrase.exerciseTypes &&
            (exerciseType in phrase.cardExerciseData[phraseExerciseCardKey(card)].orEmpty() || exerciseType in phrase.exerciseData)))
}

/** Matches the normalized JSON key used by the bundled phrase loader. */
private fun phraseExerciseCardKey(card: HanziCard): String =
    card.hanzi.trim().replace(Regex("\\d+$"), "") + "\u0000" + card.pinyin.trim().lowercase().replace(Regex("\\s+"), "")

private fun contextExerciseAvailable(
    card: HanziCard,
    type: ExerciseType,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: List<HanziCard>,
): Boolean {
    val linked = linkedPhrases(card, phrasePool, type)
    if (linked.none { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseWords(phrase, knownPhraseCards).orEmpty().size >= 2)
        }) return false
    return when (type) {
        ExerciseType.CONFUSABLE_WORDS -> linked.any { type in it.exerciseData } || card.hanzi in confusableOptions
        else -> type.isContextExercise()
    }
}

private fun availableContextExercises(
    card: HanziCard?,
    phrasePool: List<DictionaryPhrase>,
    knownPhraseCards: List<HanziCard>,
): List<ExerciseType> = card?.let { current ->
    contextExerciseTypes.filter { contextExerciseAvailable(current, it, phrasePool, knownPhraseCards) }
} ?: emptyList()

/** Splits the Chinese part of a phrase exclusively into words already known to the learner. */
private fun phraseWords(
    phrase: DictionaryPhrase,
    knownPhraseCards: List<HanziCard>,
): List<String>? {
    val text = phrase.content.filter { it in '\u3400'..'\u9fff' }
    if (text.isEmpty()) return null
    val knownWords = knownPhraseCards
        .map { it.hanzi.trim().replace(Regex("\\d+$"), "") }
        .filter(String::isNotBlank)
        .distinct()
        .sortedByDescending(String::length)
    val words = mutableListOf<String>()
    var index = 0
    while (index < text.length) {
        val word = knownWords.firstOrNull { text.startsWith(it, index) } ?: return null
        words += word
        index += word.length
    }
    return words
}

private fun phraseCanBeRead(phrase: DictionaryPhrase, knownPhraseCards: List<HanziCard>): Boolean =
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
    knownPhraseCards: List<HanziCard>,
    phrasePresentationCounts: Map<Long, Int> = emptyMap(),
    phraseOrderStreaks: Map<Long, Int> = emptyMap(),
): TrainingQuestion {
    val related = linkedPhrases(card, phrasePool, type)
        .filter { phrase ->
            phraseCanBeRead(phrase, knownPhraseCards) &&
                (type != ExerciseType.SENTENCE_ORDER || phraseWords(phrase, knownPhraseCards).orEmpty().size >= 2)
        }
    check(related.isNotEmpty()) { "Context exercise requires a phrase linked to the current card" }
    val phrase = related.minWith(compareBy<DictionaryPhrase> { phrasePresentationCounts[it.id] ?: 0 }
        .thenBy { it.textKey }.thenBy { it.number })
    fun sentenceTokens(words: List<String>): List<String> {
        val distractorCount = if (phrase.translation.isBlank()) 0 else {
            (phraseOrderStreaks[phrase.id] ?: 0).let { (it - 2).coerceIn(0, 5) }
        }
        val distractors = knownPhraseCards.map { it.hanzi.trim() }
            .filter { it.isNotBlank() && it !in words }.distinct().shuffled().take(distractorCount)
            .mapIndexed { index, word -> "x$index|$word" }
        return (words.mapIndexed { index, word -> "$index|$word" } + distractors).shuffled()
    }
    (phrase.cardExerciseData[phraseExerciseCardKey(card)]?.get(type) ?: phrase.exerciseData[type])?.let { prepared ->
        val preparedOptions = (prepared.options + prepared.correct).filter(String::isNotBlank).distinct().shuffled()
        return TrainingQuestion(
            card = card,
            type = type,
            // A sentence-order prompt must not contain the completed Chinese sentence:
            // it would reveal the answer before the learner starts the exercise.
            question = if (type == ExerciseType.SENTENCE_ORDER) phrase.translation else prepared.question,
            correctAnswer = prepared.correct,
            options = preparedOptions,
            phrase = phrase,
            orderingTokens = if (type == ExerciseType.SENTENCE_ORDER) sentenceTokens(prepared.orderingTokens.map { it.substringAfter('|') }) else prepared.orderingTokens,
            orderingAnswerSize = if (type == ExerciseType.SENTENCE_ORDER) prepared.orderingTokens.size else 0,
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
        ExerciseType.SENTENCE_ORDER -> {
            val words = checkNotNull(phraseWords(phrase, knownPhraseCards))
            TrainingQuestion(card, type, phrase.translation, words.joinToString(""), emptyList(), phrase = phrase, orderingTokens = sentenceTokens(words), orderingAnswerSize = words.size)
        }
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

private fun pinyinSyllableCount(pinyin: String): Int =
    pinyin.trim().split(Regex("\\s+")).count { it.isNotBlank() }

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
): ExerciseType {
    if (card == null) return ExerciseType.HANZI_TO_TRANSLATION
    val available = ExerciseType.entries.filter { type ->
        (!type.isContextExercise() || type in contextExercises) &&
            (!type.isAudioExercise() || audioExercisesEnabled) &&
            (type != ExerciseType.WRITE_HANZI || card.hanzi.any { it.toString() in writableHanzi }) &&
            isUnambiguousExercise(card, cards, type)
    }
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
    ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION, ExerciseType.WRITE_HANZI,
    ExerciseType.SENTENCE_GAP, ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_MATCH,
    ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS,
    ExerciseType.SENTENCE_ERROR -> true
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
                OutlinedTextField(content, { content = it }, label = { Text(tr("Фраза или текст", "Phrase or text")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pinyin, { pinyin = it }, label = { Text("Пиньинь") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(translation, { translation = it }, label = { Text("Перевод") }, minLines = 2, modifier = Modifier.fillMaxWidth())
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
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } },
    )
}

@Composable
private fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) { Text("← Назад") }
}

@Composable
private fun ImportDialog(dismiss: () -> Unit, import: (List<Triple<String, String, String>>) -> Unit) {
    var text by remember { mutableStateOf("") }
    var promptCopied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val wordListPrompt = tr(WORD_LIST_AI_PROMPT_RU, WORD_LIST_AI_PROMPT_EN)
    val rows = text.lineSequence().mapNotNull { line ->
        val p = line.split(',', ';', '\t').map(String::trim)
        if (p.size >= 3 && p.take(3).all(String::isNotBlank)) Triple(p[0], p[1], p[2]) else null
    }.toList()
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Импорт списка") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Одна строка: иероглиф, пиньинь, перевод", "One line: characters, pinyin, translation"))
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(wordListPrompt))
                    promptCopied = true
                }, modifier = Modifier.fillMaxWidth()) { Text(tr(if (promptCopied) "Промпт скопирован" else "Скопировать промпт для ИИ", if (promptCopied) "Prompt copied" else "Copy prompt for AI")) }
                OutlinedTextField(text, { text = it }, label = { Text(tr("朋友, péngyou, друг", "朋友, péngyou, friend")) }, modifier = Modifier.fillMaxWidth().height(150.dp))
                Text(tr("Будет добавлено: ${rows.size}", "Will be added: ${rows.size}"), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { import(rows) }, enabled = rows.isNotEmpty()) { Text("Импортировать") } },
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
