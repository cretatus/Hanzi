package ru.kuzmin.hanzi

import ru.kuzmin.hanzi.training.correctionExercise
import ru.kuzmin.hanzi.training.prioritizeDebtWords
import ru.kuzmin.hanzi.training.DebtStage
import ru.kuzmin.hanzi.training.CardCorrection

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
import ru.kuzmin.hanzi.training.CardAnswerMode
import ru.kuzmin.hanzi.training.ExerciseForm
import ru.kuzmin.hanzi.training.descriptor
import ru.kuzmin.hanzi.training.PhraseCycleRotation
import ru.kuzmin.hanzi.training.advancedCycleExercise
import ru.kuzmin.hanzi.training.chooseCycleIndividual
import ru.kuzmin.hanzi.training.isIndividualCycleExercise
import ru.kuzmin.hanzi.training.withDistractors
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
import ru.kuzmin.hanzi.LocalizedText as Text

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
    wordDrillAllowedIds: Set<Long> = emptySet(),
    includeUserPhrasesInMainTraining: Boolean = false,
    correctionExerciseType: ExerciseType? = null,
    onCorrectionAnswer: (TrainingQuestion, Boolean, Int) -> Unit = { _, _, _ -> },
    correctionSeriesProgress: (@Composable (HeaderAnswer?, Any?) -> ProgressPanel)? = null,
    sharedSpeech: ChineseSpeechSession? = null,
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
    var states by remember(db,localTrainingSetId,localTrainingMode,wordDrillIds,correctionExerciseType,voluntaryReview) {
        mutableStateOf(scheduledCards.associateBy { it.cardId })
    }
    var type by remember { mutableStateOf(ExerciseType.HANZI_TO_TRANSLATION) }
    var matchingBoard by remember { mutableStateOf<WordMatchingBoard?>(null) }
    var phraseMatchingQueue by remember { mutableStateOf<PhraseMatchingQueue?>(null) }
    var phraseMatchingCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var deferredLocalCompletion by remember { mutableStateOf<Map<Long, ScheduledCard>?>(null) }
    var activeIds by remember { mutableStateOf(emptyList<Long>()) }
    val isWordDrill = wordDrillIds != null
    val isPhraseTraining = localTrainingMode != LocalTrainingMode.WORDS && localTrainingSetId != null
    val usePhraseCycle = !isPhraseTraining && !isWordDrill && !voluntaryReview
    val phraseCycleRotation = remember { PhraseCycleRotation() }
    var cyclePhrasePlan by remember { mutableStateOf<Triple<Long, ExerciseType, Long>?>(null) }
    var closingCyclePhraseDebt by remember { mutableStateOf(false) }
    var cycleMatchingType by remember { mutableStateOf<ExerciseType?>(null) }
    var cycleFieldContinuation by remember { mutableStateOf<((Set<Long>) -> Unit)?>(null) }
    val phraseInterludeKey = "phrase-interlude:${localTrainingSetId ?: 0}:${localTrainingMode.name}"
    val sessionController = ru.kuzmin.hanzi.training.TrainingSessionController(
        localTrainingSetId != null, isPhraseTraining, isWordDrill, voluntaryReview)
    val isLocalTraining = !sessionController.persistsMainSession
    fun persistSession(session: TrainingSession) = db.saveTrainingSession(
        sessionController.snapshot(session,activeIds))
    var round by remember { mutableStateOf(emptyList<Long>()) }
    var correctStreak by remember { mutableIntStateOf(0) }
    var attemptRevision by remember { mutableIntStateOf(0) }
    var processingSequentialPhrase by remember { mutableStateOf(false) }
    var deferredFailedExercises by remember { mutableStateOf(emptyMap<Long, ExerciseType>()) }
    var sentenceRetryPhraseId by remember { mutableStateOf<Long?>(null) }
    var phraseQueue by remember(localTrainingSetId, localTrainingMode) { mutableStateOf(emptyList<PhraseQueueEntry>()) }
    var initialized by remember { mutableStateOf(false) }
    var isAdvancing by remember { mutableStateOf(false) }
    var advanceError by remember { mutableStateOf<String?>(null) }
    var showTrainingInfo by remember { mutableStateOf(false) }
    var showCardManagement by remember { mutableStateOf(false) }
    var queuePreviewContext by remember { mutableStateOf<ru.kuzmin.hanzi.training.TrainingQueueContext?>(null) }
    var reviewList by remember { mutableStateOf<TrainingReviewList?>(null) }
    var editingTrainingCard by remember { mutableStateOf<HanziCard?>(null) }
    var editingTrainingPhrase by remember { mutableStateOf<DictionaryPhrase?>(null) }
    var trainingEditError by remember { mutableStateOf<String?>(null) }
    var contentRevision by remember { mutableIntStateOf(0) }
    var showTrainingImport by remember { mutableStateOf(false) }
    val aiTemplates = remember(db) { db.getAiPromptTemplates() }
    val keyboardEnabled = remember(db) { db.getTrainingSettings()?.keyboardExercisesEnabled == true }
    val matchingTargetCount = remember(db) { ru.kuzmin.hanzi.training.matchingTargetPairCount(db.getTrainingSettings()?.matchingDistractorPairs ?: 2) }
    val keyboardPhraseLevels = remember(db) { if(keyboardEnabled) db.getKeyboardPhraseLevels().toMutableMap() else mutableMapOf() }
    var sessionTrainingPhrases by remember(localTrainingPhrases) { mutableStateOf(localTrainingPhrases) }
    var showLocalWordsCompleted by remember { mutableStateOf(false) }
    var postMatchDebtIds by remember { mutableStateOf(emptyList<Long>()) }
    var postMatchContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var individualBlockDebtOnly by remember { mutableStateOf(true) }
    var previousBlockType by remember { mutableStateOf<ExerciseType?>(null) }
    var showLearnedWriting by remember { mutableStateOf(false) }
    var learnedWritingRevision by remember { mutableIntStateOf(0) }
    var afterLearnedWriting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val scheduler = remember(schedulerConfig) { CardScheduler(schedulerConfig) }
    val debtPriority = remember(schedulerConfig) { ru.kuzmin.hanzi.training.DebtPriorityQueue(schedulerConfig.correctAnswersPerCycle) }
    fun readyDebt(cardId: Long): ExerciseType? = db.loadDebtScenarios().ready(listOf(cardId), DebtStage.REPAIR)
        ?.takeIf { it.cardId == cardId && it.stage == DebtStage.REPAIR }?.type
    fun scenarioRound(ordered: List<Long>, ids: List<Long>, previous: Long? = null): List<Long> {
        db.debtScenarioActiveIds = ids.toSet()
        val head = db.loadDebtScenarios().ready(ids.filter { it != previous }, DebtStage.REPAIR)
        return sessionController.prioritizeRetry(ordered, head?.cardId)
    }
    fun nextStackRound(pending: List<Long>, ids: List<Long>, previous: Long?, immediateRetry: Long? = null,
        source: Map<Long, ScheduledCard> = states): List<Long> {
        val ordered = sessionController.continueRound(scheduler,pending,ids,previous,Random.Default,immediateRetry,db.trainingLastSeen(ids))
        return if (isWordDrill || isPhraseTraining || voluntaryReview || immediateRetry != null) ordered else scenarioRound(ordered,ids,previous)
    }
    val localSetCardIds = remember(localTrainingSetId) {
        localTrainingSetId?.let(db::getSetCardIds).orEmpty()
    }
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
    fun includeFailedWordsInStack() {
        if (isWordDrill) return // Its parent owns the stack.
        val failed = db.getScheduledCardsByIds(db.loadDeferredDrillQueue().stackFailures)
            .filter { it.status==CardStatus.LEARNING && it.difficultUntil<=clock.nowMillis() }
        val ids = (activeIds+failed.map { it.cardId }).distinct()
        states = states+failed.associateBy { it.cardId }
        if (ids!=activeIds) {
            activeIds=ids
            cards=loadQueueCards(ids)
        }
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
            correctionSeriesProgress != null -> correctionSeriesProgress(answer, revision)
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
    val wordAssemblyComponents = remember(context) { lazy { runCatching { ComponentData.load(context) }.getOrDefault(emptyMap()) } }
    val voice = sharedSpeech ?: rememberChineseSpeech()
    val textToSpeech = voice.engine
    var speechUnavailable by remember { mutableStateOf(false) }
    var soundEnabled by remember(autoPronounce) { mutableStateOf(false) }
    val audioPlaybackPending = voice.pending
    LaunchedEffect(voice.initialized,autoPronounce) {
        if (voice.initialized) {
            speechUnavailable = voice.engine == null
            soundEnabled = voice.engine != null && autoPronounce
        }
    }
    LaunchedEffect(speechUnavailable) {
        if (speechUnavailable) soundEnabled = false
    }
    fun pronounce(hanzi: String) { voice.speak(hanzi,speechWarmupEnabled) }
    fun buildAllowedStack(candidates: Collection<ScheduledCard>, now: Long): List<ScheduledCard> =
        db.buildTrainingStack(sessionController,scheduler,schedulerConfig,candidates,cards,activeIds,
            wordDrillIds.orEmpty(),phraseTrainingCardIds,localSetCardIds,localTrainingSetId,firstHskLevel,learningUserSetId,now)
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
    val assemblySuccessTimes = remember(db) { db.getAssemblySuccessTimes().toMutableMap() }
    fun assemblyAllowed(phrase: DictionaryPhrase, now: Long, completedInCycle: Set<String>): Boolean {
        val last = assemblySuccessTimes[phraseContentKey(phrase.content)] ?: 0L
        return isPhraseTraining || (phraseContentKey(phrase.content) !in completedInCycle &&
            (last == 0L || now - last >= 24L * 60 * 60 * 1000))
    }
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
        val allowGrid = db.toneGridUnlocked(card.id) && canBuildToneGrid(card,db.consolidationContext)
        val result = ExerciseType.entries.filterTo(mutableSetOf()) { candidate ->
            rotationBaseAvailable(candidate,card,sourceCards,audio,writable,
                if(isWordDrill) contextExerciseTypes else contexts,allowToneGrid=allowGrid)
        }
        if (!canBuildToneGrid(card,db.consolidationContext)) result.remove(ExerciseType.HANZI_TO_TONES)
        if (ExerciseType.SENTENCE_WRITING in result &&
            linkedPhrases(card, phrasePoolFor(card, contextPhrasePool), ExerciseType.SENTENCE_WRITING).none { phrase ->
                val words = phraseWords(phrase, wordVocabulary(activeIds, sourceStates)).orEmpty()
                words.size >= 2 && words.all { word -> word.isNotEmpty() && word.all { it.toString() in writable } }
            }) result.remove(ExerciseType.SENTENCE_WRITING)
        if (!isWordDrill && !voluntaryReview && card.hanzi.any { wordAssemblyComponents.value[it.toString()]?.let { e -> e.reliable && e.leaves.size >= 2 } == true }) result += ExerciseType.HANZI_COMPONENTS
        if(keyboardEnabled && !isWordDrill && !voluntaryReview) {
            if(db.keyboardWordEligible(card.id)) {
                if(isUnambiguousExercise(card,sourceCards,ExerciseType.TRANSLATION_TO_HANZI)) result += ExerciseType.KEYBOARD_HANZI
                if(card.pinyin.isNotBlank() && '/' !in card.pinyin) result += ExerciseType.KEYBOARD_PINYIN
            }
            if(keyboardPhraseLevels.isNotEmpty() && linkedPhrases(card,phrasePoolFor(card,contextPhrasePool),ExerciseType.SENTENCE_ORDER).any { phrase ->
                phrase.id in keyboardPhraseLevels && phrase.translation.isNotBlank() &&
                    phraseOrderWords(phrase,wordVocabulary(activeIds,sourceStates),card).orEmpty().size >= 2 }) result += ExerciseType.KEYBOARD_PHRASE
        }
        if(!isWordDrill) {
            val pool=sourceCards.filter { it.id in activeIds && sourceStates[it.id]?.status == CardStatus.LEARNING }
            val eligible=db.getStandaloneMatchingEligibleIds(pool.map { it.id }) + card.id
            for(candidate in listOf(ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH)) {
                if(wordMatchingCandidates(matchingSelectionCards(pool.filter { it.id in eligible },candidate==ExerciseType.WORD_PINYIN_MATCH),card.id).size >= matchingTargetCount)
                    result += candidate
            }
        }
        return result
    }
    fun individualCycleType(card: HanziCard, previous: ExerciseType?, debts: List<ExerciseType> = emptyList(),
        audio: Boolean = soundEnabled && textToSpeech != null): ExerciseType {
        val vocabulary = (cards + card).distinctBy { it.id }
        val available = masteryTypesFor(card, vocabulary, states, audio, writingCharacters.keys, emptyList())
            .filter { it.isIndividualCycleExercise() }.toSet()
        val history = db.rotationHistory(card.id).answers
        val debt = debts.firstOrNull { it in available }
        val base = chooseCycleIndividual(available - setOf(ExerciseType.KEYBOARD_HANZI, ExerciseType.KEYBOARD_PINYIN) +
            listOfNotNull(debt), history, debt, db.consolidationPlan(card.id, false).writing.isNotEmpty(), previous)
            ?: ExerciseType.HANZI_TO_TRANSLATION
        if (debt != null) return base
        val now = clock.nowMillis()
        val lastAnswer = history.lastOrNull()?.answeredAt ?: return base
        if (now - lastAnswer > CYCLE_ADVANCED_IDLE) {
            db.saveStudyValue("cycle-advanced-reset:" + rotationAnchorKey(card), now.toString())
            return base
        }
        val after = maxOf(
            db.studyValue("cycle-advanced-reset:" + rotationAnchorKey(card))?.toLongOrNull() ?: 0L,
            history.zipWithNext().lastOrNull { (older, newer) ->
                newer.answeredAt - older.answeredAt > CYCLE_ADVANCED_IDLE
            }?.first?.answeredAt ?: 0L,
        )
        val (coverage, grid) = db.toneEvidenceSince(card, after)
        return advancedCycleExercise(base, available - listOfNotNull(previous).toSet(), history, after, audio,
            coverage || after == 0L && db.toneGridUnlocked(card.id), grid)
    }
    fun availableIndividualDebts(card: HanziCard, state: ScheduledCard): List<ExerciseType> {
        val vocabulary = (cards + card).distinctBy { it.id }
        val available = masteryTypesFor(card, vocabulary, states, soundEnabled && textToSpeech != null,
            writingCharacters.keys, emptyList())
        return state.exerciseDebts.filter { it.isIndividualCycleExercise() && it in available }
    }

    fun chooseCyclePhrase(card: HanziCard, source: Map<Long, ScheduledCard>, debtOnly: Boolean = false): Pair<DictionaryPhrase, ExerciseType>? {
        val vocabulary = wordVocabulary(activeIds, source)
        val pool = phrasePoolFor(card, contextPhrasePool)
        val lastSeen = db.studyLastPhrases()
        val now = clock.nowMillis()
        val related = linkedPhrases(card, pool)
        if (related.isEmpty()) return null
        val known by lazy { db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode) }
        val relatedIds = related.flatMap { it.linkedCardIds }.toSet()
        val debts = db.getScheduledCardsByIds(relatedIds).filter { it.status == CardStatus.LEARNING &&
            it.difficultUntil == 0L && it.exerciseDebts.any { exercise -> exercise.isContextExercise() || exercise == ExerciseType.KEYBOARD_PHRASE } }
        val debtCards = db.getCardsByIds(debts.map { it.cardId }, languageCode).associateBy { it.id }
        fun canUse(phrase: DictionaryPhrase, type: ExerciseType): Boolean {
            if (type == ExerciseType.KEYBOARD_PHRASE) return keyboardEnabled && phrase.id in keyboardPhraseLevels &&
                phrase.translation.isNotBlank() && phraseOrderWords(phrase, vocabulary, card).orEmpty().size >= 2
            val candidate = if (type == ExerciseType.SENTENCE_TRANSLATION)
                russianPhrasePool.firstOrNull { it.id == phrase.id } ?: phrase else phrase
            if (!contextExerciseAvailable(card, type, listOf(candidate), vocabulary)) return false
            if (!type.isSequential) return true
            val words = phraseWords(phrase, vocabulary).orEmpty()
            val linked = db.getCardsByIds(phrase.linkedCardIds, languageCode)
            return if (type == ExerciseType.SENTENCE_WRITING)
                ru.kuzmin.hanzi.training.drawnPhraseSteps(words, linked, known, writingCharacters.keys) != null
            else ru.kuzmin.hanzi.training.sequentialPhraseAvailable(words, linked, known)
        }
        for (debt in debts) {
            val owner = debtCards[debt.cardId] ?: continue
            for (type in debt.exerciseDebts.filter { it.isContextExercise() || it == ExerciseType.KEYBOARD_PHRASE }) {
                val key = db.debtPhraseContentKey(owner, type)
                val phrase = related.firstOrNull {
                    debt.cardId in it.linkedCardIds && (key == phraseContentKey(it.content) ||
                        key == null && debt.cardId == card.id) && canUse(it, type)
                }
                if (phrase != null) return phrase to type
            }
        }
        if (debtOnly) return null
        val levels = db.getSentenceOrderLevels()
        val full = db.getFullAssemblyPhraseIds()
        for (phrase in related.sortedBy { lastSeen[it.id] ?: 0L }) {
            val choices = contextExerciseTypes.filter {
                !it.isIndividualCycleExercise() && it != ExerciseType.SENTENCE_WRITING && canUse(phrase, it) &&
                    (it != ExerciseType.SENTENCE_TRANSLATION || translationAllowed(phrase, now))
            }
            val base = choices.minByOrNull { db.phraseTypeLastSeen(phrase.id, it) } ?: continue
            val last = lastSeen[phrase.id] ?: 0L
            val fresh = last > 0 && now - last <= CYCLE_ADVANCED_IDLE
            if (!fresh) db.saveStudyValue("cycle-phrase-reset:${phrase.id}", now.toString())
            val reset = db.studyValue("cycle-phrase-reset:${phrase.id}")?.toLongOrNull() ?: 0L
            val words = phraseOrderWords(phrase, vocabulary, card).orEmpty()
            val type = when {
                db.phraseDrawingRemaining(phrase.id, now, last) > 0 &&
                    canUse(phrase, ExerciseType.SENTENCE_WRITING) -> ExerciseType.SENTENCE_WRITING
                base == ExerciseType.SENTENCE_ORDER && fresh && phrase.id in full &&
                    (levels[phrase.id] ?: 0) >= (words.size - 3).coerceAtLeast(0) + 5 &&
                    (db.studyValue("cycle-phrase-keyboard-ready:${phrase.id}")?.toLongOrNull() ?: 0L) > reset &&
                    canUse(phrase, ExerciseType.KEYBOARD_PHRASE) && Random.nextInt(4) != 0 -> ExerciseType.KEYBOARD_PHRASE
                else -> base
            }
            return phrase to type
        }
        return null
    }
    fun trainingExerciseType(
        card: HanziCard?, cards: List<HanziCard>, previous: ExerciseType?,
        audioExercisesEnabled: Boolean = false, writableHanzi: Set<String> = emptySet(),
        contextExercises: List<ExerciseType> = emptyList(),
        priorityStates: Map<Long, ScheduledCard> = states,
    ): ExerciseType {
        if (isWordDrill || voluntaryReview) return exerciseTypeFor(card, cards, previous, audioExercisesEnabled,
            if (voluntaryReview) emptySet() else writableHanzi, firstReviewHistory = reviewHistoryFor(card, priorityStates))
        if (usePhraseCycle && card != null) {
            db.setMasteryTypes(card.id, masteryTypesFor(card, cards, priorityStates, audioExercisesEnabled, writableHanzi, contextExercises))
            cyclePhrasePlan = null
            val state = priorityStates[card.id]
            if (state != null && !db.phraseCycleCovered(state)) {
                chooseCyclePhrase(card, priorityStates)?.let { (phrase, exercise) ->
                    cyclePhrasePlan = Triple(card.id, exercise, phrase.id)
                    return exercise
                }
            }
            return individualCycleType(card, previous, state?.exerciseDebts.orEmpty(), audioExercisesEnabled)
        }
        return exerciseTypeFor(card, cards, previous, audioExercisesEnabled, writableHanzi, contextExercises,
            firstReviewHistory = reviewHistoryFor(card, priorityStates))
    }

    fun dedicatedPhraseDebts(queue: List<PhraseQueueEntry>): Map<Long, List<ExerciseType>> {
        val ids = queue.mapTo(hashSetOf()) { it.phraseId }
        val phrases = sessionTrainingPhrases.filter { it.id in ids }
        val byKey = phrases.groupBy { phraseContentKey(it.content) }
        val entries = db.loadDebtScenarios().entries.filter {
            it.type in setOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS,
                ExerciseType.SENTENCE_WRITING, ExerciseType.KEYBOARD_PHRASE)
        }
        val eligible = db.getScheduledCardsByIds(entries.map { it.cardId }).filter {
            it.status == CardStatus.LEARNING && it.difficultUntil == 0L
        }.associateBy { it.cardId }
        val owners = db.getCardsByIds(eligible.keys, languageCode).associateBy { it.id }
        val result = mutableMapOf<Long, MutableList<ExerciseType>>()
        for (entry in entries) {
            if (entry.type !in eligible[entry.cardId]?.exerciseDebts.orEmpty()) continue
            val owner = owners[entry.cardId] ?: continue
            val key = db.debtPhraseContentKey(owner, entry.type)
            val linked = if (key == null) phrases else byKey[key].orEmpty()
            for (phrase in linked.filter { entry.cardId in it.linkedCardIds }) {
                result.getOrPut(phrase.id) { mutableListOf() }.add(entry.type)
            }
        }
        return result
    }

    fun dedicatedPhraseExercise(entry: PhraseQueueEntry, retry: ExerciseType?, debts: List<ExerciseType>,
        debtOnly: Boolean): ExerciseType? {
        val phrase = sessionTrainingPhrases.firstOrNull { it.id == entry.phraseId }
            ?: return null
        val card = cards.firstOrNull { it.id == entry.cardId }
        val now = clock.nowMillis()
        val lastSeen = db.studyLastPhrases()[phrase.id] ?: 0L
        val fresh = lastSeen > 0 && now - lastSeen <= CYCLE_ADVANCED_IDLE
        if (!debtOnly && lastSeen > 0 && !fresh)
            db.saveStudyValue("cycle-phrase-reset:${phrase.id}", now.toString())
        val marker = db.studyValue("cycle-phrase-keyboard-ready:${phrase.id}")?.toLongOrNull() ?: 0L
        val reset = db.studyValue("cycle-phrase-reset:${phrase.id}")?.toLongOrNull() ?: 0L
        val available = keyboardEnabled && fresh && card != null &&
            marker > reset && phrase.id in db.getFullAssemblyPhraseIds() &&
            phrase.id in keyboardPhraseLevels && phrase.translation.isNotBlank() &&
            phraseOrderWords(phrase, sessionPhraseVocabulary, card).orEmpty().size >= 2
        val words = phraseWords(phrase, sessionPhraseVocabulary).orEmpty()
        val linked by lazy { db.getCardsByIds(phrase.linkedCardIds, languageCode) }
        val known by lazy { db.getKnownPhraseCards(firstHskLevel, activeIds.toSet(), languageCode) }
        val forceAssembly = localTrainingMode == LocalTrainingMode.NEW_PHRASES &&
            phrase.id !in db.getFullAssemblyPhraseIds() &&
            db.getPhraseWordCardIds(listOf(phrase), sessionPhraseVocabulary)[phrase.id].orEmpty().let { ids ->
                ru.kuzmin.hanzi.training.skipNewPhraseChain(true, ids, db.getScheduledCardsByIds(ids), now)
            }
        fun canUse(exercise: ExerciseType): Boolean = when (exercise) {
            ExerciseType.SENTENCE_ORDER -> true
            ExerciseType.SENTENCE_STEPS -> !forceAssembly && ru.kuzmin.hanzi.training.sequentialPhraseAvailable(words, linked, known)
            ExerciseType.SENTENCE_WRITING -> !forceAssembly &&
                ru.kuzmin.hanzi.training.drawnPhraseSteps(words, linked, known, writingCharacters.keys) != null
            ExerciseType.KEYBOARD_PHRASE -> !forceAssembly && available
            else -> false
        }
        if (retry != null && canUse(retry)) return retry
        debts.filter(::canUse)
            .minByOrNull { db.phraseTypeLastSeen(phrase.id, it) }?.let { return it }
        if (debtOnly) return null
        if (db.phraseDrawingRemaining(phrase.id, now, lastSeen) > 0 && canUse(ExerciseType.SENTENCE_WRITING))
            return ExerciseType.SENTENCE_WRITING
        val base = listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS).filter(::canUse)
            .minBy { db.phraseTypeLastSeen(phrase.id, it) }
        return if (base == ExerciseType.SENTENCE_ORDER && available && Random.nextInt(4) != 0)
            ExerciseType.KEYBOARD_PHRASE else base
    }

    fun nextDedicatedPhraseQueue(queue: List<PhraseQueueEntry>, retryId: Long?): List<PhraseQueueEntry> {
        val lastSeen = db.studyLastPhrases()
        val debts = dedicatedPhraseDebts(queue)
        val due = queue.filter { entry -> debts[entry.phraseId]?.let {
            dedicatedPhraseExercise(entry, null, it, debtOnly = true) != null
        } == true }.mapTo(hashSetOf()) { it.phraseId }
        return queue.sortedWith(compareBy<PhraseQueueEntry> { it.phraseId != retryId }
            .thenBy { it.phraseId !in due }.thenBy { lastSeen[it.phraseId] ?: 0L })
    }

    fun phraseTrainingExercise(queue: List<PhraseQueueEntry>, retry: ExerciseType? = null): ExerciseType {
        val entry = queue.firstOrNull() ?: return ExerciseType.SENTENCE_ORDER
        return dedicatedPhraseExercise(entry, retry, dedicatedPhraseDebts(listOf(entry))[entry.phraseId].orEmpty(),
            debtOnly = false) ?: ExerciseType.SENTENCE_ORDER
    }

    LaunchedEffect(Unit) {
        val recovered = withContext(Dispatchers.IO) { db.recoverPendingCardFailure() }
        if (recovered.isNotEmpty()) states = states + recovered.associateBy { it.cardId }
        if (voluntaryReview) {
            round = initialCards.map { it.id }.filter { states[it]?.isAvailableForVoluntaryReview(clock.nowMillis()) == true }
            activeIds = round
            type = trainingExerciseType(round.firstOrNull()?.let { id -> cards.find { it.id == id } }, cards, null)
            initialized = true
            return@LaunchedEffect
        }
        if (isWordDrill) {
            if(correctionExerciseType != null) {
                activeIds=wordDrillIds.orEmpty()
                round=activeIds
                type=correctionExerciseType
                initialized=true
                return@LaunchedEffect
            }
            val savedDrill = db.loadDeferredDrillQueue()
            val plannedIds = savedDrill.seriesIds ?: wordDrillIds.orEmpty()
            val now = clock.nowMillis()
            val retryIds = savedDrill.active.mapTo(hashSetOf()) { it.cardId }
            val stored = db.getScheduledCardsByIds(plannedIds).filter {
                it.cardId in wordDrillAllowedIds || it.cardId in retryIds && it.totalPresentations > 0
            }.map {
                when {
                    it.status == CardStatus.NEW -> scheduler.beginCycle(it).copy(enqueuedAt = now)
                    it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now -> scheduler.beginCycle(it)
                    else -> it
                }
            }
            val allowed = stored.mapTo(hashSetOf()) { it.cardId }
            val ids = plannedIds.filter { it in allowed }
            if (ids != plannedIds) db.saveDeferredDrillQueue(savedDrill.retainSeriesCards(allowed))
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
            val active = db.getScheduledCards(checkNotNull(localTrainingSetId)).filter {
                it.status == CardStatus.LEARNING && it.difficultUntil == 0L
            }.sortedWith(compareBy({ it.enqueuedAt }, { it.cardId }))
            activeIds = active.map { it.cardId }
            states = states + active.associateBy { it.cardId }
            cards = loadQueueCards(activeIds)
            val savedParts = db.studyValue(phraseInterludeKey)?.split('|').orEmpty()
            val retryId = savedParts.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 }
            sentenceRetryPhraseId = retryId?.takeIf { id -> initialPhraseQueue.any { it.phraseId == id } }
            phraseQueue = nextDedicatedPhraseQueue(initialPhraseQueue, sentenceRetryPhraseId)
            type = phraseTrainingExercise(phraseQueue, sentenceRetryPhraseId?.let {
                savedParts.getOrNull(2)?.let { name -> ExerciseType.entries.firstOrNull { it.name == name } }
            })
            initialized = true
            return@LaunchedEffect
        }
        val saved = if (isLocalTraining) null else db.getTrainingSession()
        activeIds=saved?.activeCardIds.orEmpty()
        sentenceRetryPhraseId = saved?.sentenceRetryPhraseId
        val savedBoard = saved?.matchingBoard
        if (saved?.phraseMatchingQueue != null) {
            type = saved.exerciseType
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
            if (round.isEmpty()) round = nextStackRound(emptyList(),activeIds,null)
            correctStreak = saved.correctStreak
            val savedCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
            val availableContext = availableContextExercises(savedCard, contextPhrasePool, knownPhraseCards)
            type = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (
                savedCard?.let { readyDebt(it.id) } != null) {
                trainingExerciseType(savedCard, cards, null, soundEnabled && textToSpeech != null,
                    writingCharacters.keys, availableContext)
            } else if (!keyboardEnabled && saved.exerciseType in ru.kuzmin.hanzi.training.keyboardTypes) {
                trainingExerciseType(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isContextExercise() && saved.exerciseType !in availableContext) {
                trainingExerciseType(savedCard, cards, null, audioExercisesEnabled = soundEnabled && textToSpeech != null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType.isAudioExercise() && !(soundEnabled && textToSpeech != null)) {
                trainingExerciseType(savedCard, cards, null, writableHanzi = writingCharacters.keys, contextExercises = availableContext)
            } else if (saved.exerciseType in setOf(ExerciseType.HANZI_TO_TONES,ExerciseType.HANZI_TO_TONE_GRID) &&
                (savedCard == null || !canBuildToneExercise(savedCard.pinyin) || saved.exerciseType==ExerciseType.HANZI_TO_TONE_GRID &&
                    (!db.toneGridUnlocked(savedCard.id) || !canBuildToneGrid(savedCard,db.consolidationContext)))) {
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
            round = if (isPhraseTraining) emptyList() else nextStackRound(emptyList(),activeIds,null)
            val startingCard = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val knownPhraseCards = if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
            val availableContext = availableContextExercises(startingCard, contextPhrasePool, knownPhraseCards)
            val startingType = if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else trainingExerciseType(
                startingCard, cards, null,
                audioExercisesEnabled = soundEnabled && textToSpeech != null,
                writableHanzi = writingCharacters.keys,
                contextExercises = availableContext,
            )
            type = startingType
        }
        if (sentenceRetryPhraseId == null && !isWordDrill && !isPhraseTraining && !voluntaryReview) {
            val next = scenarioRound(round,activeIds)
            if (next.firstOrNull() != round.firstOrNull()) {
                round = next
                val card = cards.firstOrNull { it.id == round.firstOrNull() }
                type = trainingExerciseType(card,cards,null,soundEnabled && textToSpeech!=null,writingCharacters.keys,
                    availableContextExercises(card,contextPhrasePool,wordVocabulary(activeIds)))
            }
        }
        if(!isLocalTraining) persistSession(TrainingSession(type,round,correctStreak,sentenceRetryPhraseId=sentenceRetryPhraseId))
        initialized = true
    }

    if (!initialized) return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    fun continueAfterLearnedWriting(continuation: () -> Unit) {
        if (db.firstLearningWritingQueue().isEmpty()) continuation() else {
            afterLearnedWriting = continuation
            showLearnedWriting = true
        }
    }
    val pendingLearnedWriting = remember(attemptRevision, matchingBoard, phraseMatchingQueue,
        processingSequentialPhrase, showLearnedWriting, learnedWritingRevision) {
        if (showLearnedWriting || !isWordDrill && !voluntaryReview && !processingSequentialPhrase &&
            matchingBoard == null && phraseMatchingQueue == null) db.firstLearningWritingQueue().firstOrNull() else null
    }
    if (pendingLearnedWriting != null) {
        LearnedWordWritingPractice(db, pendingLearnedWriting, writingCharacters, learnedWritingRevision,
            soundEnabled, ::pronounce, onBack, hanziFontMode) {
            learnedWritingRevision++
            if (db.firstLearningWritingQueue().isEmpty()) {
                showLearnedWriting = false
                val continuation = afterLearnedWriting
                afterLearnedWriting = null
                continuation?.invoke()
            }
        }
        return
    }
    fun startIndividualBlock(ids: List<Long>, debtOnly: Boolean, continuation: () -> Unit) {
        individualBlockDebtOnly = debtOnly
        if (ids.isEmpty()) continuation() else {
            postMatchContinuation = continuation
            postMatchDebtIds = ids
        }
    }
    fun startPostMatchDebts(continuation: () -> Unit) {
        val scenarios = db.loadDebtScenarios().entries
        val candidates = (scenarios.map { it.cardId } + db.readTrainingReviewList(false).map { it.cardId }).distinct()
        val eligible = db.getScheduledCardsByIds(candidates).filter {
            it.status == CardStatus.LEARNING && it.difficultUntil == 0L && it.exerciseDebts.isNotEmpty()
        }.associateBy { it.cardId }
        val debtCards = db.getCardsByIds(eligible.keys, languageCode).associateBy { it.id }
        val boardIds = matchingBoard?.displayIds.orEmpty()
        val ordered = if (usePhraseCycle) candidates else boardIds + activeIds + candidates
        val ids = ordered.asSequence().distinct().filter { id ->
            val state = eligible[id] ?: return@filter false
            val card = debtCards[id] ?: return@filter false
            availableIndividualDebts(card, state).isNotEmpty()
        }.take(3).toList()
        startIndividualBlock(ids, true, continuation)
    }
    fun resumePhraseCycle() {
        round = round.filter { id -> id in activeIds && states[id]?.status == CardStatus.LEARNING }
        if (round.isEmpty()) round = nextStackRound(emptyList(), activeIds, null)
        val next = cards.firstOrNull { it.id == round.firstOrNull() }
        val context = availableContextExercises(next, contextPhrasePool, wordVocabulary(activeIds))
        type = trainingExerciseType(next, cards, previousBlockType, soundEnabled && textToSpeech != null,
            writingCharacters.keys, context)
        if (!isLocalTraining) persistSession(TrainingSession(type, round, correctStreak))
        attemptRevision++
    }
    fun afterCycleDebts(phraseIds: Set<Long>, fieldIds: Set<Long>) {
        val extras = round.asSequence().filter { it !in phraseIds && it !in fieldIds }
            .filter { states[it]?.let { card -> card.status == CardStatus.LEARNING && card.difficultUntil == 0L && card.exerciseDebts.isEmpty() } == true }
            .takeWhile { id ->
                val card = cards.firstOrNull { it.id == id } ?: return@takeWhile true
                db.phraseCycleCovered(states.getValue(id)) ||
                    linkedPhrases(card, phrasePoolFor(card, contextPhrasePool)).none { phraseCanBeRead(it, wordVocabulary(activeIds)) }
            }
            .take(3).toList()
        startIndividualBlock(extras, false) {
            round = round.filterNot { it in extras }
            val debtIds = db.loadDebtScenarios().entries.asSequence()
                .filter { it.type.isContextExercise() || it.type == ExerciseType.KEYBOARD_PHRASE }
                .map { it.cardId }.distinct().toList()
            val debtStates = db.getScheduledCardsByIds(debtIds).filter {
                it.status == CardStatus.LEARNING && it.difficultUntil == 0L
            }.associateBy { it.cardId }
            val debtCards = db.getCardsByIds(debtStates.keys, languageCode).associateBy { it.id }
            val debt = debtIds.firstNotNullOfOrNull { id ->
                val card = debtCards[id] ?: return@firstNotNullOfOrNull null
                chooseCyclePhrase(card, states, debtOnly = true)?.let { (phrase, exercise) -> Triple(id, exercise, phrase.id) }
            }
            if (debt == null) resumePhraseCycle() else {
                val state = debtStates.getValue(debt.first)
                states = states + (state.cardId to state)
                activeIds = (activeIds + state.cardId).distinct()
                cards = loadQueueCards(activeIds)
                closingCyclePhraseDebt = true
                cyclePhrasePlan = debt
                round = listOf(debt.first) + round.filterNot { it == debt.first }
                type = debt.second
                attemptRevision++
            }
        }
    }
    fun finishCycleField(fieldIds: Set<Long>) {
        val continuation = cycleFieldContinuation ?: return
        cycleFieldContinuation = null
        cycleMatchingType = null
        matchingBoard = null
        phraseMatchingQueue = null
        phraseMatchingCards = emptyList()
        continuation(fieldIds)
    }
    fun afterCycleWords(phraseIds: Set<Long>, allowMatching: Boolean, continuation: (Set<Long>) -> Unit) {
        val schedules = db.getScheduledCardsByIds(activeIds)
        val pool = schedules.filter { it.status == CardStatus.LEARNING && it.difficultUntil == 0L && it.cycleCorrect < 5 }
            .map { it.cardId }.toSet()
        val matchingTypes = if (allowMatching) listOf(ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH) else emptyList()
        val board = matchingTypes.firstNotNullOfOrNull { exercise ->
            val fresh = pool - phraseCycleRotation.recentlyMatched(exercise)
            if (fresh.size < ru.kuzmin.hanzi.training.WORD_MATCHING_PAIR_COUNT) return@firstNotNullOfOrNull null
            val pinyin = exercise == ExerciseType.WORD_PINYIN_MATCH
            val eligible = cards.filter { it.id in fresh }
            val pairs = wordMatchingCandidates(matchingSelectionCards(eligible, pinyin), limit = matchingTargetCount)
            if (pairs.size != matchingTargetCount) return@firstNotNullOfOrNull null
            val count = ru.kuzmin.hanzi.training.WORD_MATCHING_PAIR_COUNT - matchingTargetCount
            val field = ru.kuzmin.hanzi.training.makeWordMatchingBoard(pairs)
            val complete = field.withDistractors(matchingSelectionCards(eligible, pinyin), count)
            complete.takeIf { it.leftOrder.size == ru.kuzmin.hanzi.training.WORD_MATCHING_PAIR_COUNT && it.distractorCount == count }
                ?.let { exercise to it }
        }
        if (board == null) startPostMatchDebts { continuation(emptySet()) }
        else {
            cycleMatchingType = board.first
            matchingBoard = board.second
            val ids = board.second.wordOrder
            phraseMatchingCards = loadQueueCards(board.second.displayIds).filter { it.id in board.second.displayIds }
            phraseMatchingQueue = PhraseMatchingQueue(ids, remainingIds = emptyList(), shownIds = ids,
                requiredIds = ids.filter { it in phraseIds })
            db.recordMatchingPresentation(ids)
            db.recordTrainingPresentation(phraseMatchingCards)
            cycleFieldContinuation = continuation
        }
    }
    fun runPhraseWordCycle(phrase: DictionaryPhrase, vocabulary: PhraseVocabulary,
        afterWords: (Set<Long>) -> Unit) {
        val words = db.getPhraseWordCardIds(listOf(phrase), vocabulary)[phrase.id].orEmpty().toSet()
        val now = clock.nowMillis()
        val eligible = db.getScheduledCardsByIds(words).filter {
            it.difficultUntil == 0L && it.status != CardStatus.MASTERED &&
                (it.status != CardStatus.REVIEW_WAITING || it.nextReviewAt <= now)
        }.associateBy { it.cardId }
        val practice = words.mapNotNull { id -> eligible[id]?.let { previous ->
            scheduler.beginCycle(previous).let { active ->
                if (previous.status == CardStatus.NEW) active.copy(enqueuedAt = now) else active
            }
        } }
        db.saveScheduledCards(practice)
        states = states + practice.associateBy { it.cardId }
        activeIds = (activeIds + practice.map { it.cardId }).distinct()
        cards = loadQueueCards(activeIds)
        continueAfterLearnedWriting {
            startIndividualBlock(practice.map { it.cardId }, false) { afterWords(words) }
        }
    }
    fun finishDedicatedPhraseCycle(phraseIds: Set<Long>, fieldIds: Set<Long>, retryType: ExerciseType?) {
        val extras = if (!wordExercisesAfterMatching) emptyList() else
            db.getScheduledCardsByIds(activeIds).associateBy { it.cardId }.let { stored ->
                activeIds.filter { id -> id !in phraseIds && id !in fieldIds && stored[id]?.let {
                    it.status == CardStatus.LEARNING && it.difficultUntil == 0L && it.exerciseDebts.isEmpty()
                } == true }.take(3)
            }
        startIndividualBlock(extras, false) {
            activeIds = (activeIds - extras.toSet()) + extras.filter { it in activeIds }
            phraseQueue = nextDedicatedPhraseQueue(phraseQueue, sentenceRetryPhraseId)
            type = phraseTrainingExercise(phraseQueue,
                retryType.takeIf { sentenceRetryPhraseId == phraseQueue.firstOrNull()?.phraseId })
            attemptRevision++
        }
    }
    if (postMatchDebtIds.isNotEmpty()) {
        val debtId = postMatchDebtIds.first()
        val debtCard = remember(debtId) { db.getCardsByIds(listOf(debtId), languageCode).firstOrNull() }
        val debtState = remember(debtId) { db.getScheduledCardsByIds(listOf(debtId)).firstOrNull() }
        val eligibleDebts = remember(debtId, debtCard, debtState) {
            if (debtCard == null || debtState == null) emptyList() else availableIndividualDebts(debtCard, debtState)
        }
        if (debtCard == null || debtState == null || debtState.status != CardStatus.LEARNING || debtState.difficultUntil != 0L ||
            individualBlockDebtOnly && eligibleDebts.isEmpty()) {
            LaunchedEffect(debtId) {
                postMatchDebtIds = postMatchDebtIds.drop(1)
                if (postMatchDebtIds.isEmpty()) { val next = postMatchContinuation; postMatchContinuation = null; next?.invoke() }
            }
        } else {
            val debtType = remember(debtId, individualBlockDebtOnly, previousBlockType) {
                individualCycleType(debtCard, previousBlockType, eligibleDebts)
            }
            key(debtId, debtType) {
                Training(initialCards = (cards + debtCard).distinctBy { it.id }, scheduledCards = listOf(debtState),
                    firstHskLevel = firstHskLevel, learningUserSetId = learningUserSetId, localTrainingSetId = null,
                    localTrainingSetName = localTrainingSetName, localTrainingMode = LocalTrainingMode.WORDS,
                    phraseTrainingUserTextsOnly = false, localTrainingPhrases = emptyList(), localPhraseKnownCards = PhraseVocabulary(emptyList()),
                    schedulerConfig = schedulerConfig, phraseCorrectAnswersRequired = phraseCorrectAnswersRequired,
                    autoPronounce = autoPronounce, languageCode = languageCode, db = db, clock = clock, onBack = onBack,
                    onPhraseTrainingCompleted = {}, matchWordsAfterPhrase = false, wordExercisesAfterMatching = false,
                    wordDrillIds = listOf(debtId), hanziFontMode = hanziFontMode, correctionExerciseType = debtType,
                    sharedSpeech = voice, onCorrectionAnswer = { question, correct, credit ->
                        val now = clock.nowMillis()
                        val updated = db.withAnswerTransaction {
                            db.clearPendingCardFailure()
                            val old = db.getScheduledCardsByIds(listOf(debtId)).single()
                            question.writingHanzi?.let { glyph -> writingCharacters[glyph]?.let {
                                db.recordWritingResult(debtId, glyph, it.strokes.size, correct && credit > 0)
                            } }
                            val result = db.calculateCardAnswer(scheduler, old, correct, now, question.type, credit, mode = CardAnswerMode.CORRECTION)
                            db.saveScheduledCards(listOf(result))
                            db.recordToneProgress(question.card, question.toneSyllableIndex, question.toneGridLevel, correct, now)
                            if (question.type != ExerciseType.WRITE_HANZI || credit != -1)
                                db.recordAnswer(debtId, correct, exerciseType = question.type.name, answeredAt = now)
                            result
                        }
                        val before = states
                        states = refillAfterAnswer(before, states + (debtId to updated))
                        activeIds = states.values.filter { it.status == CardStatus.LEARNING && it.difficultUntil == 0L &&
                            (it.cardId in activeIds || it.cardId !in before || before[it.cardId]?.status != CardStatus.LEARNING) }.map { it.cardId }
                        cards = loadQueueCards(activeIds)
                        refreshPhraseAvailability(before, states)
                        previousBlockType = question.type
                        phraseCycleRotation.record(question.type, listOf(debtId))
                        continueAfterLearnedWriting {
                            postMatchDebtIds = postMatchDebtIds.drop(1)
                            if (postMatchDebtIds.isEmpty()) { val next = postMatchContinuation; postMatchContinuation = null; next?.invoke() }
                        }
                    })
            }
        }
        return
    }
    val guidedActiveIds = if (isPhraseTraining) (activeIds + states.values.filter {
        it.status == CardStatus.LEARNING && it.difficultUntil == 0L && it.exerciseDebts.isNotEmpty()
    }.map { it.cardId }).distinct() else activeIds
    if (!isWordDrill && !voluntaryReview) db.debtScenarioActiveIds = guidedActiveIds.toSet()
    else if (!isWordDrill) db.debtScenarioActiveIds = emptySet()
    // Do not interrupt a partially assembled sentence or matching board.
    // Once the answer has been committed, guided practice owns the screen and
    // never calls the ordinary answer/progress path.
    val pendingCorrection = remember(states,attemptRevision,matchingBoard,phraseMatchingQueue,processingSequentialPhrase,initialized) {
        if (isWordDrill || voluntaryReview || processingSequentialPhrase || matchingBoard != null || phraseMatchingQueue != null) null
        else if (db.studyValue("guided-after-error") == "0") null
        else db.loadDebtScenarios().ready(guidedActiveIds, DebtStage.GUIDED)
            ?.let { CardCorrection(it.cardId,it.type,guided=true) }
    }
    if (pendingCorrection != null) {
        val repairCard = remember(pendingCorrection.cardId) { db.getCardsByIds(listOf(pendingCorrection.cardId),languageCode).firstOrNull() }
        val pendingRepair = remember(pendingCorrection,attemptRevision) { db.getScheduledCardsByIds(listOf(pendingCorrection.cardId)).firstOrNull() }
        fun discardCorrection() {
            db.saveDeferredDrillQueue(db.loadDeferredDrillQueue().finishCorrection(pendingCorrection.cardId))
            val scenarios = db.loadDebtScenarios()
            db.saveDebtScenarios(scenarios.copy(entries = scenarios.entries.filterNot { it.cardId == pendingCorrection.cardId }))
            attemptRevision++
        }
        if(repairCard==null || pendingRepair==null || pendingRepair.difficultUntil>0) {
            LaunchedEffect(pendingCorrection) { discardCorrection() }
            return
        }
        fun refreshCorrectionStack(updated: ScheduledCard) {
            if(isPhraseTraining || isWordDrill || voluntaryReview || phraseMatchingQueue != null || matchingBoard != null) return
            val previous=round.firstOrNull()
            if(updated.status!=CardStatus.LEARNING || updated.difficultUntil!=0L) {
                val stack=buildAllowedStack(states.values,clock.nowMillis())
                db.saveScheduledCards(stack)
                states=states+stack.associateBy { it.cardId }
                activeIds=stack.map { it.cardId }
                cards=loadQueueCards(activeIds)
            }
            round=nextStackRound(round,activeIds,null,sentenceRetryPhraseId?.let { previous })
            if(round.firstOrNull()!=previous || round.firstOrNull()?.let { readyDebt(it) } != null) {
                val next=round.firstOrNull()?.let { id -> cards.firstOrNull { it.id==id } }
                type=trainingExerciseType(next,cards,null,soundEnabled && textToSpeech!=null,writingCharacters.keys,
                    availableContextExercises(next,contextPhrasePool,wordVocabulary(activeIds)))
            }
            if(!isLocalTraining) persistSession(TrainingSession(type,round,correctStreak,matchingBoard,phraseMatchingQueue,sentenceRetryPhraseId))
        }
        if(!pendingCorrection.guided) {
            val correctionType=remember(pendingCorrection,attemptRevision) {
                correctionExercise(pendingCorrection) { requested ->
                    isUnambiguousExercise(repairCard,cards,requested) &&
                        (requested != ExerciseType.HANZI_TO_TONE_GRID || canBuildToneGrid(repairCard,db.consolidationContext))
                }
            }
            key(pendingCorrection.cardId,attemptRevision) {
                Training(listOf(repairCard),listOf(pendingRepair),firstHskLevel,learningUserSetId,null,localTrainingSetName,
                    LocalTrainingMode.WORDS,false,emptyList(),PhraseVocabulary(emptyList()),schedulerConfig,
                    phraseCorrectAnswersRequired,autoPronounce,languageCode,db,clock,onBack,{},
                    matchWordsAfterPhrase=false,speechWarmupEnabled=speechWarmupEnabled,wordExercisesAfterMatching=false,
                    wordDrillIds=listOf(repairCard.id),hanziFontMode=hanziFontMode,
                    queueContext={
                        val parent = queueContext?.invoke() ?: ru.kuzmin.hanzi.training.TrainingQueueContext(
                            activeIds, round, localTrainingSetName, isPhraseTraining)
                        ru.kuzmin.hanzi.training.correctionQueueContext(parent, repairCard.id)
                    },
                    correctionExerciseType=correctionType, sharedSpeech=voice,
                    correctionSeriesProgress = { answer, revision -> seriesProgress(answer, revision) },
                    onCorrectionAnswer={ correctionQuestion, correct, _ ->
                    val now=clock.nowMillis()
                    val before=states
                    val changed=db.commitCardCorrection(pendingCorrection,correctionQuestion.type,correct,scheduler,now,
                        if(!sessionController.persistsMainSession) null else if(correct) correctStreak+1 else 0)
                    reviewHistoryCache.remove(changed.cardId)
                    states=refillAfterAnswer(before,before+(changed.cardId to changed))
                    correctStreak=if(correct) correctStreak+1 else 0
                    if(correct) checkLocalWordsCompleted(before,states)
                    refreshPhraseAvailability(before,states)
                    refreshCorrectionStack(changed)
                    attemptRevision++
                })
            }
            return
        }
        fun completeRepair(writingHanzi: String?) {
            val updated = db.completeGuidedCorrection(pendingRepair,clock.nowMillis(),writingHanzi)
            states=states + (updated.cardId to updated)
            if (updated.difficultUntil > 0) {
                deferredFailedExercises=deferredFailedExercises - updated.cardId
            }
            refreshCorrectionStack(updated)
            attemptRevision++
        }
        LaunchedEffect(pendingCorrection) {
            withContext(Dispatchers.IO) { db.recordTrainingPresentation(listOf(repairCard)) }
        }
        run {
            val practice = remember(pendingRepair.cardId,pendingRepair.cycleErrors) {
                val options=mutableListOf<Pair<TrainingQuestion?,WritingCharacter?>>()
                ru.kuzmin.hanzi.training.nextGuidedWritingCharacter(repairCard.hanzi, writingCharacters.keys,
                    db.lastGuidedWritingCharacter(repairCard))?.let(writingCharacters::get)?.let { options += null to it }
                val vocab=wordVocabulary(activeIds)
                val pool=phrasePoolFor(repairCard,contextPhrasePool)
                if(contextExerciseAvailable(repairCard,ExerciseType.SENTENCE_ORDER,pool,vocab)) {
                    options += makeContextQuestion(repairCard,ExerciseType.SENTENCE_ORDER,pool,vocab) to null
                }
                if(ru.kuzmin.hanzi.training.canAssembleWord(ru.kuzmin.hanzi.data.cardHanziKey(repairCard.hanzi)))
                    options += makeQuestion(repairCard,cards,cards,cards,ExerciseType.WORD_ASSEMBLY,componentParts=wordAssemblyComponents.value) to null
                if(canBuildToneGrid(repairCard,db.consolidationContext))
                    db.toneQuestion(repairCard,ExerciseType.HANZI_TO_TONE_GRID,soundEnabled && textToSpeech!=null,guided=true)?.let { options += it to null }
                componentAssemblyQuestion(repairCard,wordAssemblyComponents.value,cards)?.let { options += it to null }
                val preference = ru.kuzmin.hanzi.training.guidedPracticePreference(pendingCorrection.exerciseType)
                options.minByOrNull { (q,w) -> preference.indexOf(if (w != null) ExerciseType.WRITE_HANZI else q?.type ?: ExerciseType.HANZI_TO_TRANSLATION).let { if(it<0) Int.MAX_VALUE else it } } ?: (null to null)
            }
            EducationalPractice(repairCard,practice.first,practice.second,soundEnabled,::pronounce,
                { completeRepair(practice.second?.hanzi) },onBack,hanziFontMode)
            return
        }
    }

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
    fun loadPhraseMatchingFillers(excludedIds: Collection<Long>, stackIds: Collection<Long>): List<HanziCard> {
        val stored = followupStates()
        // Only active/due words use the latest-answer priority. Reading that
        // history for every new or learned card cannot affect the ordering.
        val now = clock.nowMillis()
        val priorityIds = stored.filter { it.status == CardStatus.LEARNING ||
            it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }.map { it.cardId }
        val actualStack=stackIds.toSet()+stored.filter { it.status==CardStatus.LEARNING && it.cardId in localSetCardIds }
            .take(schedulerConfig.workingStackSize).map { it.cardId }
        val stackOrder=orderedPhraseMatchingFillers(stored.filter { it.cardId in actualStack && it.difficultUntil <= now &&
            (it.status == CardStatus.LEARNING || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now) },
            db.getPhraseMatchingPreferredIds(priorityIds),localSetCardIds,
            db.getMatchingLastSeen(actualStack.toList()),matchingSeenIds,now)
        val reviews=db.matchingReviewCards(stackOrder,now,localTrainingSetId,languageCode).map { it.id }
        val candidates=(stackOrder+reviews).distinct().filter { it !in excludedIds }
        val excludedMatching=db.getPhraseMatchingExcludedIds(candidates)
        val ids=candidates.filter { it !in excludedMatching }
        val loaded = db.getCardsByIds(ids, languageCode).associateBy { it.id }
        return ids.mapNotNull(loaded::get)
    }
    val pendingPhraseMatch = phraseMatchingQueue
    if (pendingPhraseMatch != null) {
        val fieldType = cycleMatchingType ?: ExerciseType.WORD_MATCH
        fun followupResumeType() = round.firstOrNull()?.let { deferredFailedExercises[it] } ?: ExerciseType.WORD_MATCH
        fun saveFollowup() {
            if (!isLocalTraining && cycleMatchingType == null) persistSession(TrainingSession(followupResumeType(), round, correctStreak,
                matchingBoard, phraseMatchingQueue, sentenceRetryPhraseId))
        }
        fun finishPhraseMatchingField(startDrill: Boolean = true, skipRemaining: Boolean = false) {
            if (!isPhraseTraining && !isWordDrill && !voluntaryReview)
                debtPriority.finished(matchingBoard?.displayIds.orEmpty().toSet())
            if (startDrill && ru.kuzmin.hanzi.training.shouldStartMatchingDrill(isPhraseTraining, wordExercisesAfterMatching)) {
                val board = matchingBoard
                val count = board?.wordOrder.orEmpty().count { it !in pendingPhraseMatch.requiredIds }
                val ranks = db.curriculumCardRanks()
                val stored = (db.getLocalScheduledTrainingCards(checkNotNull(localTrainingSetId)) +
                    db.curriculumUnstudiedCards()).distinctBy { it.cardId }.filter {
                    (it.cardId in localSetCardIds || it.cardId in ranks) &&
                        (it.status == CardStatus.NEW || it.status == CardStatus.LEARNING ||
                            it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= clock.nowMillis())
                }
                val excludedWords = db.getCardsByIds(board?.displayIds.orEmpty(), languageCode).map(::phraseMatchingWordKey).toSet()
                val excluded = db.getCardsByIds(stored.map { it.cardId }, languageCode)
                    .filter { phraseMatchingWordKey(it) in excludedWords }.map { it.id }.toSet()
                val drill = postMatchingDrillIds(stored, excluded, localSetCardIds,
                    ranks, count, clock.nowMillis(), scheduler)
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
            if (!skipRemaining && pendingPhraseMatch.remainingIds.isNotEmpty()) {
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
                type = phraseTrainingExercise(phraseQueue,
                    type.takeIf { sentenceRetryPhraseId == phraseQueue.firstOrNull()?.phraseId })
            } else {
                val stack = buildAllowedStack(states.values, clock.nowMillis())
                db.saveScheduledCards(stack)
                states = states + stack.associateBy { it.cardId }
                activeIds = stack.map { it.cardId }
                cards = loadQueueCards(activeIds)
                round = nextStackRound(round,activeIds,null)
                round = scenarioRound(round,activeIds)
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
                    wordDrillAllowedIds = remember(localSetCardIds) { localSetCardIds + db.curriculumCardRanks().keys },
                    wordDrillTotal=total, sharedSpeech=voice,
                    correctionSeriesProgress = { answer, revision -> seriesProgress(answer,revision) },
                    hanziFontMode = hanziFontMode,
                    queueContext = { ru.kuzmin.hanzi.training.TrainingQueueContext(
                        activeIds.filter { states[it]?.status == CardStatus.LEARNING }, round,
                        localTrainingSetName, isPhraseTraining) },
                    onWordDrillProgress = { remaining -> continueAfterLearnedWriting {
                        val before = states
                        includeFailedWordsInStack()
                        states = refillAfterAnswer(before, states + db.getScheduledCardsByIds(drillCards.map { it.id }).associateBy { it.cardId })
                        refreshPhraseAvailability(before, states)
                        drillCards.forEach { reviewHistoryCache.remove(it.id) }
                        checkLocalWordsCompleted(before, states)
                        phraseMatchingQueue = pendingPhraseMatch.copy(drillRemainingIds = remaining)
                        saveFollowup()
                    } }) }
            }
            return
        }
        // A rotation field already has all its cards. Older follow-ups may need fillers.
        val fillerSnapshot = remember(pendingPhraseMatch.wordIds, pendingPhraseMatch.shownIds, matchingBoard?.wordOrder?.toSet(), languageCode) {
            if (cycleMatchingType != null) return@remember emptyList<Long>() to emptyList<HanziCard>()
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
                states = states + db.getScheduledCardsByIds(board.displayIds).associateBy { it.cardId }
                db.recordMatchingPresentation(board.wordOrder)
                db.recordTrainingPresentation(db.getCardsByIds(board.displayIds))
                matchingSeenIds = matchingSeenIds + board.wordOrder
                phraseMatchingQueue = pendingPhraseMatch.start(board, content)
                saveFollowup()
            },
            onPair = { left, right, after ->
                try {
                    val before = states
                    val streak = if (left == right) correctStreak + 1 else 0
                    val session = if (isLocalTraining || cycleMatchingType != null) null else TrainingSession(followupResumeType(), round, streak, after, phraseMatchingQueue, sentenceRetryPhraseId)
                    val (nextStates, refresh) = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                        val updated = db.recordPairWithCorrections(left, right, scheduler, clock.nowMillis(), session,
                            allowLearned = true, type = fieldType, ordinaryRetries = !isPhraseTraining)
                        if(after.complete) db.recordDebtScenarioSuccess(after.matched)
                        val next = refillAfterAnswer(before, before + updated.associateBy { it.cardId })
                        next to preparePhraseAvailability(before, next)
                    } }
                    states = nextStates
                    if (left == right && !isPhraseTraining && !isWordDrill && !voluntaryReview)
                        debtPriority.earned(before[left], nextStates[left], group = true)
                    if (left != right) includeFailedWordsInStack()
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
            onNext = {
                if (matchingBoard?.complete == true) {
                    val fieldIds = matchingBoard?.displayIds.orEmpty().toSet()
                    phraseCycleRotation.record(fieldType, fieldIds)
                    continueAfterLearnedWriting {
                        startPostMatchDebts {
                            if (cycleFieldContinuation == null) finishPhraseMatchingField() else finishCycleField(fieldIds)
                        }
                    }
                }
            },
            onUnavailable = {
                if (cycleFieldContinuation == null) finishPhraseMatchingField(startDrill = false, skipRemaining = true)
                else startPostMatchDebts { finishCycleField(emptySet()) }
            },
            requiredIds = pendingPhraseMatch.remainingIds,
            pinyinMode = fieldType == ExerciseType.WORD_PINYIN_MATCH,
            correctAnswersRequired = schedulerConfig.correctAnswersPerCycle,
            reviewStartingCorrectAnswers = schedulerConfig.reviewStartingCorrectAnswers,
            aiTemplates = aiTemplates,
            aiExpressions = { shown ->
                val fresh = db.getCardsByIds(shown.map { it.id }).associateBy { it.id }
                ru.kuzmin.hanzi.training.aiWordExpressions(shown.map { fresh[it.id] ?: it })
            },
            correctCounts = matchingCycleCorrectCounts(states.values, schedulerConfig.correctAnswersPerCycle, clock.nowMillis(), schedulerConfig.reviewStartingCorrectAnswers),
            scheduledStates = states,
            learnedIds = learnedMatchingWordIds(states.values, clock.nowMillis()),
            hanziFontMode = hanziFontMode,
            previouslyCorrectIds = remember(matchingBoard?.wordOrder?.toSet(), content) {
                db.getCardsByIds(matchingBoard?.wordOrder.orEmpty())
                    .filter { it.correctAnswers > 0 }.mapTo(mutableSetOf()) { it.id }
            },
        )
        return
    }

    // Phrase-only sessions still require one scored individual answer between
    // group exercises. The marker survives leaving or restarting the app.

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
            val pool=db.matchingReviewCards(activeIds,clock.nowMillis(),localTrainingSetId,languageCode)
            val eligible = db.getStandaloneMatchingEligibleIds(pool.map { it.id })
            pool.filter { it.id in eligible }
        }
        val availableIds = ordinaryFillers.map { it.id }.toSet()
        val ordinaryCards = (ordinaryFillers + cards.filter { it.id in boardCards }).distinctBy { it.id }
        fun finishMatchingBoard() {
            debtPriority.finished(matchingBoard?.displayIds.orEmpty().toSet())
            val played = matchingBoard?.matched.orEmpty()
            val stack = buildAllowedStack(states.values, clock.nowMillis())
            db.saveScheduledCards(stack)
            states = states + stack.associateBy { it.cardId }
            activeIds = stack.map { it.cardId }
            cards = loadQueueCards(activeIds)
            round = nextStackRound(round.filter { it !in played },activeIds,currentId)
            val next = round.firstOrNull()?.let { id -> cards.firstOrNull { it.id == id } }
            val vocabulary = wordVocabulary(activeIds)
            type = trainingExerciseType(next, cards, matchingType, soundEnabled && textToSpeech != null,
                writingCharacters.keys, availableContextExercises(next, contextPhrasePool, vocabulary))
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
                val shown=db.getScheduledCardsByIds(board.displayIds).map {
                    if(it.cardId in board.wordOrder && it.status==CardStatus.REVIEW_WAITING && it.nextReviewAt<=clock.nowMillis())
                        scheduler.beginCycle(it) else it
                }
                db.saveScheduledCards(shown)
                states = states + shown.associateBy { it.cardId }
                cards = loadQueueCards(board.displayIds)
                db.recordMatchingPresentation(board.wordOrder)
                db.recordTrainingPresentation(db.getCardsByIds(board.displayIds))
                matchingSeenIds = matchingSeenIds + board.wordOrder
                if (!isLocalTraining) persistSession(TrainingSession(matchingType, round, correctStreak, board))
            },
            onPair = { left, right, after ->
                try {
                    val before = states
                    val streak = if (left == right) correctStreak + 1 else 0
                    val session = if (isLocalTraining) null else TrainingSession(matchingType, round, streak, after)
                    states = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                        val updated = db.recordPairWithCorrections(left, right, scheduler, clock.nowMillis(), session,
                            type = matchingType, ordinaryRetries = true)
                        if(after.complete) db.recordDebtScenarioSuccess(after.matched)
                        refillAfterAnswer(before, before + updated.associateBy { it.cardId })
                    } }
                    if (left == right) debtPriority.earned(before[left], states[left], group = true)
                    if (left != right) includeFailedWordsInStack()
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
            onUnavailable = { finishMatchingBoard() },
            onNext = {
                if (matchingBoard?.complete == true) {
                    phraseCycleRotation.record(matchingType, matchingBoard?.displayIds.orEmpty())
                    continueAfterLearnedWriting { startPostMatchDebts { finishMatchingBoard() } }
                }
            },
            correctCounts = matchingCycleCorrectCounts(states.values, schedulerConfig.correctAnswersPerCycle, clock.nowMillis(), schedulerConfig.reviewStartingCorrectAnswers),
            scheduledStates = states,
            learnedIds = learnedMatchingWordIds(states.values, clock.nowMillis()),
            pinyinMode = matchingType == ExerciseType.WORD_PINYIN_MATCH,
            correctAnswersRequired = schedulerConfig.correctAnswersPerCycle,
            reviewStartingCorrectAnswers = schedulerConfig.reviewStartingCorrectAnswers,
            aiTemplates = aiTemplates,
            aiExpressions = { shown ->
                val fresh = db.getCardsByIds(shown.map { it.id }).associateBy { it.id }
                ru.kuzmin.hanzi.training.aiWordExpressions(shown.map { fresh[it.id] ?: it })
            },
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
    fun prioritizeDebtPhrase(pool: List<DictionaryPhrase>): List<DictionaryPhrase> {
        cyclePhrasePlan?.takeIf { it.first == currentCard.id && it.second == type }?.let { plan ->
            return pool.filter { it.id == plan.third }
        }
        if (isPhraseTraining || readyDebt(currentCard.id) != type) return pool
        val key = db.debtPhraseContentKey(currentCard,type) ?: return pool
        val vocab = wordVocabulary(activeIds)
        return pool.filter { phraseContentKey(it.content)==key && phraseCanBeRead(it,vocab) && currentCard.id in it.linkedCardIds }.ifEmpty { pool }
    }
    val phrasePool = prioritizeDebtPhrase(phrasePoolFor(currentCard, contextPhrasePool)).let { pool ->
        if (!usePhraseCycle && !isPhraseTraining && (type == ExerciseType.SENTENCE_ORDER || type.isSequential) &&
            readyDebt(currentCard.id) != type) {
            val completed = db.assemblyCycleSuccesses(currentCard, states[currentCard.id]?.enqueuedAt ?: 0L)
            pool.filter { assemblyAllowed(it, clock.nowMillis(), completed) }
        } else pool
    }
    val currentRussianPhrasePool = prioritizeDebtPhrase(phrasePoolFor(currentCard, russianPhrasePool))
    val knownPhraseCards = remember(firstHskLevel, activeIds, states, languageCode, isPhraseTraining, cards, sessionPhraseVocabulary) {
        if (voluntaryReview) PhraseVocabulary() else if (isPhraseTraining) sessionPhraseVocabulary else wordVocabulary(activeIds)
    }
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
    val chainCheckRequest = remember(type, localTrainingMode, phraseTrainingPhrase, attemptRevision, states) { Any() }
    val chainCheck by produceState<Pair<Any, Boolean>?>(null, chainCheckRequest) {
        val phrase = phraseTrainingPhrase
        val shouldCheck = type == ExerciseType.SENTENCE_STEPS && localTrainingMode == LocalTrainingMode.NEW_PHRASES &&
            phrase != null && retainedQuestion == null
        val skip = if (!shouldCheck) false else withContext(Dispatchers.IO) {
            val ids = db.getPhraseWordCardIds(listOf(checkNotNull(phrase)), knownPhraseCards)[phrase.id].orEmpty()
            ru.kuzmin.hanzi.training.skipNewPhraseChain(true, ids, db.getScheduledCardsByIds(ids), clock.nowMillis())
        }
        value = chainCheckRequest to skip
    }
    if (type == ExerciseType.SENTENCE_STEPS && localTrainingMode == LocalTrainingMode.NEW_PHRASES &&
        phraseTrainingPhrase != null && retainedQuestion == null) {
        if (chainCheck?.first !== chainCheckRequest) return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        if (chainCheck?.second == true) {
            LaunchedEffect(chainCheckRequest) { type = ExerciseType.SENTENCE_ORDER }
            return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
    val assemblyQuestionCycle = remember(currentId, type, attemptRevision) { states[currentId]?.enqueuedAt ?: 0L }
    val sequentialRequest = remember(currentId, type, attemptRevision, activeIds, phrasePool, knownPhraseCards,
        phrasePresentationCounts, phraseTrainingPhrase, isPhraseTraining, contentRevision, languageCode) { Any() }
    val activeSnapshot = activeIds.toSet()
    val sequentialPrepared by produceState<Pair<Any, TrainingQuestion?>?>(null, sequentialRequest) {
        if (type.isSequential && retainedQuestion == null) {
            val prepared = withContext(Dispatchers.Default) {
                val candidates = if (isPhraseTraining) listOfNotNull(phraseTrainingPhrase)
                    else linkedPhrases(currentCard, phrasePool, type)
                        .filter { phraseCanBeRead(it, knownPhraseCards) }
                val known by lazy { db.getKnownPhraseCards(firstHskLevel, activeSnapshot, languageCode) }
                candidates.sortedBy { phrasePresentationCounts[it.id] ?: 0 }.firstNotNullOfOrNull { phrase ->
                    val words = phraseWords(phrase, knownPhraseCards) ?: return@firstNotNullOfOrNull null
                    val linked = db.getCardsByIds(phrase.linkedCardIds, languageCode)
                    val steps = (if (type == ExerciseType.SENTENCE_WRITING)
                        ru.kuzmin.hanzi.training.drawnPhraseSteps(words, linked, known, writingCharacters.keys)
                        else ru.kuzmin.hanzi.training.sequentialPhraseSteps(words, linked, known))
                        ?: return@firstNotNullOfOrNull null
                    TrainingQuestion(currentCard, type, phrase.translation, phrase.content,
                        emptyList(), phrase = phrase, sequentialSteps = steps,
                        sequentialAudioPrompt = ru.kuzmin.hanzi.training.useSequentialListening(soundEnabled, textToSpeech != null, Random.nextBoolean()))
                }
            }
            value = sequentialRequest to prepared
        }
    }
    if (type.isSequential && retainedQuestion == null && sequentialPrepared?.first !== sequentialRequest) {
        return Box(Modifier.fillMaxSize()) {
            BackButton(onBack, Modifier.align(Alignment.TopStart).padding(20.dp))
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
    val question = remember(currentId, type, attemptRevision, cards, activeIds, phrasePool, knownPhraseCards, phrasePresentationCounts, phraseOrderStreaks, phraseTrainingPhrase, isPhraseTraining, sentenceRetryPhraseId, retainedQuestion, sequentialPrepared) {
        val generated = if (retainedQuestion != null) checkNotNull(retainedQuestion)
        else if (type == ExerciseType.HANZI_TO_TONES || type == ExerciseType.HANZI_TO_TONE_GRID)
            db.toneQuestion(currentCard,type,soundEnabled && textToSpeech!=null) ?: makeQuestion(currentCard,rotationCards,sameSetCards,cards,ExerciseType.HANZI_TO_TRANSLATION)
        else if (type == ExerciseType.KEYBOARD_HANZI || type == ExerciseType.KEYBOARD_PINYIN) db.keyboardWordQuestion(currentCard,type)
        else if (type == ExerciseType.KEYBOARD_PHRASE) {
            val phrase = (if (isPhraseTraining) listOfNotNull(phraseTrainingPhrase)
                else linkedPhrases(currentCard,phrasePool,ExerciseType.SENTENCE_ORDER)).filter {
                it.id in keyboardPhraseLevels && it.translation.isNotBlank() && phraseOrderWords(it,knownPhraseCards,currentCard).orEmpty().size>=2
            }.minByOrNull { phrasePresentationCounts[it.id] ?: 0 }
            if(phrase == null && isPhraseTraining && phraseTrainingPhrase != null)
                makeContextQuestion(currentCard, ExerciseType.SENTENCE_ORDER, listOf(phraseTrainingPhrase), knownPhraseCards,
                    phrasePresentationCounts, phraseOrderStreaks, sentenceWordsOverride = phraseWords(phraseTrainingPhrase, knownPhraseCards))
            else if(phrase == null) makeQuestion(currentCard,rotationCards,sameSetCards,cards,ExerciseType.HANZI_TO_TRANSLATION,
                fallbackAnswerCards={fallbackAnswerCards.value})
            else {
                val words = checkNotNull(phraseOrderWords(phrase,knownPhraseCards,currentCard))
                val anchor = words.indexOf(ru.kuzmin.hanzi.data.cardHanziKey(currentCard.hanzi)).coerceAtLeast(0)
                val count = (keyboardPhraseLevels[phrase.id] ?: 1).coerceIn(1,words.size)
                val missing = (listOf(anchor) + words.indices.filter { it != anchor }.shuffled()).take(count).toSet()
                val task = ru.kuzmin.hanzi.training.SentenceOrderTask(words,missing,emptyList(),phrase.content)
                val separators = ru.kuzmin.hanzi.training.sentenceOrderSeparators(phrase.content,words)
                val masked = buildString { words.forEachIndexed { index,word ->
                    append(separators[index]); append(if(index in missing) "[${missing.sorted().indexOf(index)+1}]" else word)
                }; append(separators.last()) }
                TrainingQuestion(currentCard,type,phrase.translation + "\n" + masked,
                    missing.sorted().joinToString(" | ") { words[it] },emptyList(),phrase=phrase,sentenceOrderTask=task)
            }
        }
        else if (type.isSequential) {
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
                    (cyclePhrasePlan?.third == it.id || readyDebt(currentCard.id) == type || translationAllowed(it, clock.nowMillis()))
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
            componentParts = if (type == ExerciseType.WORD_ASSEMBLY || type == ExerciseType.HANZI_COMPONENTS) wordAssemblyComponents.value else emptyMap(),
            writingCharacterFor = { characters ->
                val unfinished = db.consolidationPlan(currentCard.id, false).writing
                selectWritingCharacter(characters.filter { it in unfinished }.ifEmpty { characters }, db::getWritingProgress) {
                writingCharacters.getValue(it).strokes.size
            } }) { hanzi ->
            db.getWritingProgress(hanzi).requiredTailStrokes
        }
        if (retainedQuestion != null || generated.type != ExerciseType.SENTENCE_ORDER || generated.phrase == null || generated.sentenceOrderTask == null) generated
        else {
            val phrase = generated.phrase
            val linked = db.getCardsByIds(phrase.linkedCardIds,languageCode)
            val schedules = db.getScheduledCardsByIds(linked.map { it.id }).associateBy { it.cardId }
            val debts = linked.filter { card ->
                ExerciseType.SENTENCE_ORDER in schedules[card.id]?.exerciseDebts.orEmpty() &&
                    db.debtPhraseContentKey(card,ExerciseType.SENTENCE_ORDER) == phraseContentKey(phrase.content)
            }.map { cardHanziKey(it.hanzi) }.toSet()
            val task = generated.sentenceOrderTask.prioritizeDebtWords(cardHanziKey(generated.card.hanzi), debts)
            generated.copy(sentenceOrderTask = task, orderingTokens = task.tokens, orderingAnswerSize = task.answerSize)
        }
    }
    if ((type.isSequential || type == ExerciseType.HANZI_TO_TONES || type == ExerciseType.HANZI_TO_TONE_GRID || type == ExerciseType.HANZI_COMPONENTS || type in ru.kuzmin.hanzi.training.keyboardTypes ||
            readyDebt(currentCard.id) == type || cyclePhrasePlan?.let { it.first == currentCard.id && it.second == type } == true) && question.type != type) {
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
    // The attempt owns the generated mask and token IDs from the first displayed frame,
    // not only after Check. Vocabulary/TTS/editor refreshes must not rebuild its template.
    SideEffect {
        if (retainedQuestion == null && question.type == type) retainedQuestion = question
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
                val completedAssembly = correct && question.type == ExerciseType.SENTENCE_ORDER && question.sentenceOrderTask?.isFullAssembly == true
                val fullyAssembled = current.phraseId in fullAssemblyPhraseIds || completedAssembly
                val wordsLearned = phraseWordsLearned(queuePhraseWordIds[current.phraseId].orEmpty(),
                    (linkedWordStates + wordStates).values, clock.nowMillis())
                val next = advanceNewPhraseQueue(queue, correct, fullyAssembled && wordsLearned) { it.phraseId }
                if (!correct) next else {
                    val assembled = if (completedAssembly)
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
    val fixedWordChoices = question.usesFixedWordChoices()
    var selected by remember(currentId, type, attemptRevision) { mutableStateOf<String?>(null) }
    var sequentialHadErrors by remember(currentId, type, attemptRevision) { mutableStateOf(false) }
    var writingCorrectCredit by remember(currentId, type, attemptRevision) { mutableIntStateOf(0) }
    fun selectAnswer(answer: String, credit: Int = 1) {
        if (selected != null) return
        val answerCredit = if (type == ExerciseType.KEYBOARD_PINYIN) ru.kuzmin.hanzi.training.keyboardWordCredit(question.keyboardWordTask,answer) else credit
        if (!isPhraseTraining && (answer != question.correctAnswer ||
                type == ExerciseType.WRITE_HANZI && credit == -1 ||
                question.toneSyllableIndex != null || question.toneGridLevel > 0 ||
                type == ExerciseType.KEYBOARD_PHRASE ||
                states[question.card.id]?.exerciseDebts?.contains(question.type) == true)) {
            db.checkpointCardFailure(question,answer,answerCredit,when {
                correctionExerciseType != null -> CardAnswerMode.CORRECTION
                voluntaryReview -> CardAnswerMode.VOLUNTARY
                isWordDrill -> CardAnswerMode.EXTRA_SERIES
                else -> CardAnswerMode.ORDINARY
            },schedulerConfig,clock.nowMillis(),sessionController.persistsMainSession)
        }
        retainedQuestion = question
        writingCorrectCredit = answerCredit
        selected = answer
    }
    fun rememberDrillFailure() {
        if (!isWordDrill || correctionExerciseType != null) return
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
        type == ExerciseType.KEYBOARD_PINYIN && writingCorrectCredit < 0 -> ((schedule?.cycleCorrect ?: 0)+writingCorrectCredit).coerceAtLeast(0)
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
    reviewList?.let { list ->
        val answer = selected?.takeUnless { type.isSequential }?.let { HeaderAnswer(question, it,
            if (type == ExerciseType.WRITE_HANZI || type == ExerciseType.KEYBOARD_PINYIN) writingCorrectCredit else 1,
            phraseOnly = isPhraseTraining, voluntary = voluntaryReview,
            mode = when { correctionExerciseType != null -> CardAnswerMode.CORRECTION
                voluntaryReview -> CardAnswerMode.VOLUNTARY
                isWordDrill -> CardAnswerMode.EXTRA_SERIES
                else -> CardAnswerMode.ORDINARY }) }
        TrainingReviewListsDialog(list, db, languageCode, schedulerConfig, clock.nowMillis(), answer,
            onChanged = { updated -> states = states + (updated.cardId to updated); attemptRevision++ }) { reviewList = null }
    }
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
    if (showTrainingImport) ImportDialog(
        dismiss = { showTrainingImport = false; trainingEditError = null },
        errorText = trainingEditError, correctionsOnly = true,
    ) { rows, _ ->
        try {
            db.correctExistingCardListRows(rows)
            refreshEditedContent()
            showTrainingImport = false
        } catch (error: Exception) { trainingEditError = error.message ?: "Не удалось импортировать список." }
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
                    reviewHistoryCache.remove(cardId)
                    db.saveScheduledCards(listOf(changed))
                    val stack = buildAllowedStack(nextStates.values, now)
                    nextStates = nextStates + stack.associateBy { it.cardId }
                    db.saveScheduledCards(stack)
                    val nextActiveIds = stack.map { it.cardId }
                    val nextCards = loadQueueCards(nextActiveIds)
                    val nextRound = nextStackRound(roundBeforeChange.drop(1),nextActiveIds,cardId)
                    val nextCard = nextRound.firstOrNull()?.let { id -> nextCards.firstOrNull { it.id == id } }
                    val deferredAfterChange = deferredBeforeChange - cardId
                    val nextVocabulary = wordVocabulary(nextActiveIds,nextStates)
                    val availableContext = availableContextExercises(nextCard, contextPhrasePool, nextVocabulary)
                    val nextType = trainingExerciseType(nextCard, nextCards, typeBeforeChange, audioExercisesEnabled, writingCharacters.keys, availableContext, nextStates)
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
    LaunchedEffect(currentId, type, question.phrase?.id, attemptRevision) {
        withContext(Dispatchers.IO) {
            db.recordTrainingPresentation(listOf(question.card))
            question.toneSyllableIndex?.let { db.recordToneProgress(question.card,it,0,false,clock.nowMillis()) }
        }
    }
    LaunchedEffect(currentId, type, attemptRevision) {
        if (!isPhraseTraining && !isWordDrill && !voluntaryReview)
            debtPriority.shown(question.card.id, type, states[question.card.id])
    }
    LaunchedEffect(currentId, type, question.phrase?.id) {
        if (type.isContextExercise() || type == ExerciseType.KEYBOARD_PHRASE) question.phrase?.id?.let { phraseId ->
            withContext(Dispatchers.IO) { db.recordPhrasePresentation(phraseId) }
            if (usePhraseCycle || isPhraseTraining) withContext(Dispatchers.IO) {
                db.recordPhraseTypeSeen(phraseId, question.type, clock.nowMillis())
            }
        }
    }
    LaunchedEffect(currentId, type, attemptRevision, question.writingPromptSource, soundEnabled, textToSpeech) {
        if (selected == null && type.hasSpokenPrompt(question.writingPromptSource) && soundEnabled && textToSpeech != null) pronounce(question.card.hanzi)
    }
    LaunchedEffect(currentId, selected, soundEnabled, textToSpeech) {
        if (selected != null && !type.isAssemblyExercise() && !type.isSequential && type != ExerciseType.WRITE_HANZI && soundEnabled && textToSpeech != null) {
            pronounce(question.card.hanzi)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(20.dp).testTag("training.card.${currentCard.id}")) {
        Column(Modifier.fillMaxSize()) {
        val headerAnswer=selected?.takeUnless { type.isSequential }?.let { HeaderAnswer(question,it,
            if (type == ExerciseType.WRITE_HANZI || type == ExerciseType.KEYBOARD_PINYIN) writingCorrectCredit else 1,
            phraseOnly=isPhraseTraining,voluntary=voluntaryReview,
            mode=when { correctionExerciseType!=null -> CardAnswerMode.CORRECTION
                voluntaryReview -> CardAnswerMode.VOLUNTARY
                isWordDrill -> CardAnswerMode.EXTRA_SERIES
                else -> CardAnswerMode.ORDINARY }) }
        val sequentialTarget = question.sequentialSteps.getOrNull(sequentialNavigation.index.intValue)?.target
        val sequentialComplete = type.isSequential && selected != null
        val statusPanel=if (type.isSequential && sequentialComplete) {
            val events = sequentialNavigation.balanceEvents
            val balance = events.sumOf { it.change }
            fun signed(value: Int) = if (value >= 0) "+$value" else value.toString()
            val words = question.sequentialSteps.flatMap { it.options + it.target }.associateBy { it.id }
            ProgressPanel(signed(balance), tr("Баланс сборки фразы", "Phrase assembly balance"), buildString {
                appendLine(tr("Баланс: ${signed(balance)}", "Balance: ${signed(balance)}"))
                appendLine(tr("Правильных ответов: ${events.count { it.correct }}", "Correct answers: ${events.count { it.correct }}"))
                appendLine(tr("Ошибок: ${events.count { !it.correct }}", "Errors: ${events.count { !it.correct }}"))
                appendLine(if (type == ExerciseType.SENTENCE_WRITING)
                    tr("Без подсказок: +1 для изучаемого слова, 0 для выученного. Подсказки уменьшают прогресс слова.",
                        "No hints: +1 for a learning word, 0 for a learned word. Hints reduce word progress.")
                    else tr("Правильный ответ по изучаемому слову: +1; по выученному: 0. При ошибке вычитаются счётчики обеих карточек.",
                        "A correct answer adds 1 for a learning word, 0 for a learned word. An error subtracts both cards' counters."))
                events.forEach { event ->
                    val target = words[event.left]?.hanzi.orEmpty()
                    val choice = words[event.right]?.hanzi.orEmpty()
                    if (event.correct) appendLine("✓ $target: ${signed(event.change)}")
                    else if (type == ExerciseType.SENTENCE_WRITING) appendLine("✗ $target: ${signed(event.change)}")
                    else appendLine("✗ $target → $choice: ${signed(event.change)} (${signed(-event.leftLost)}, ${signed(-event.rightLost)})")
                }
            })
        } else if (type.isSequential && sequentialTarget != null)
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
                    DropdownMenuItem(text = { Text(tr("Показать сложные карточки", "Show difficult cards")) },
                        modifier = Modifier.testTag("training.showDifficult"), enabled = !isAdvancing,
                        onClick = { showCardManagement = false; reviewList = TrainingReviewList.DIFFICULT })
                    DropdownMenuItem(text = { Text(tr("Показать долги", "Show exercise debts")) },
                        modifier = Modifier.testTag("training.showDebts"), enabled = !isAdvancing,
                        onClick = { showCardManagement = false; reviewList = TrainingReviewList.DEBTS })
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
                            showTrainingImport = true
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
        if (type.isSequential) {
            SequentialPhraseContent(question, { if (soundEnabled) pronounce(it) }, onAttempt = { target, choice ->
                retainedQuestion = question
                processingSequentialPhrase = true
                val previouslyLearned = sequentialNavigation.previouslyLearned.toSet()
                val (result, readyDebt) = withContext(Dispatchers.IO) {
                    db.withAnswerTransaction {
                        val now = clock.nowMillis()
                        val before = db.getScheduledCardsByIds(listOf(target.id, choice.id).distinct())
                        val counts = matchingCycleCorrectCounts(before, schedulerConfig.correctAnswersPerCycle,
                            now, schedulerConfig.reviewStartingCorrectAnswers)
                        val learned = learnedMatchingWordIds(before, now)
                        val protected = previouslyLearned + learned
                        val event = ru.kuzmin.hanzi.training.sequentialPhraseBalanceEvent(target.id, choice.id, counts,
                            learned,schedulerConfig.reviewStartingCorrectAnswers,protected)
                        val updated = db.recordPairWithCorrections(target.id, choice.id, scheduler, now,
                            allowLearned = true, type = ExerciseType.SENTENCE_STEPS, previouslyLearned = protected)
                        Triple(updated, event, protected) to
                            (target.id == choice.id && before.firstOrNull { it.cardId == target.id }?.exerciseDebts?.contains(type) == true)
                    }
                }
                val (changed, balanceEvent, protected) = result
                if (target.id == choice.id && !isPhraseTraining && !isWordDrill && !voluntaryReview)
                    changed.forEach { debtPriority.earned(states[it.cardId], it, group = true) }
                if (readyDebt) sequentialNavigation.debtWords.add(target.id)
                sequentialNavigation.previouslyLearned.addAll(protected)
                sequentialNavigation.balanceEvents.add(balanceEvent)
                if (target.id != choice.id) sequentialHadErrors = true
                states = states + changed.associateBy { it.cardId }
                if (target.id != choice.id) includeFailedWordsInStack()
                changed.forEach { reviewHistoryCache.remove(it.cardId) }
                true
            },
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("training.content"),
                navigation = sequentialNavigation,
                writingCharacters = writingCharacters,
                onWrittenWord = { target, successful, hints ->
                    retainedQuestion = question
                    processingSequentialPhrase = true
                    val protectedBefore = sequentialNavigation.previouslyLearned.toSet()
                    val (result, readyDebt) = withContext(Dispatchers.IO) {
                        val ready = hints == 0 && db.getScheduledCardsByIds(listOf(target.id)).firstOrNull()
                            ?.exerciseDebts?.contains(type) == true
                        db.recordDrawnPhraseWord(target.id, successful, hints, scheduler, schedulerConfig,
                            clock.nowMillis(), protectedBefore) to ready
                    }
                    val (changed, event, protected) = result
                    if (hints == 0 && !isPhraseTraining && !isWordDrill && !voluntaryReview)
                        debtPriority.earned(states[changed.cardId], changed, group = true)
                    if (readyDebt) sequentialNavigation.debtWords.add(target.id)
                    sequentialNavigation.previouslyLearned.addAll(protected)
                    sequentialNavigation.balanceEvents.add(event)
                    if (hints > 0) sequentialHadErrors = true
                    states = states + (changed.cardId to changed)
                    if (hints > 0) includeFailedWordsInStack()
                    reviewHistoryCache.remove(changed.cardId)
                    true
                },
                onWritingChainComplete = { retainedQuestion = question; selected = question.correctAnswer })
        } else ExerciseAnswerBody(
            question, selected, sentenceSlots, { sentenceSlots = it },
            onAnswer = { answer -> selectAnswer(answer) },
            onWritingCompleted = { credit ->
                selectAnswer(if (credit > 0) question.correctAnswer else "__writing_failed__",credit)
            },
            onHint = { rememberDrillFailure() },
            pronounce = ::pronounce,
            soundEnabled = soundEnabled && textToSpeech != null,
            feedbackCard = feedbackCard, feedbackPhrase = feedbackPhrase,
            wordFont = wordFont, handwrittenWord = handwrittenWord, wordFontAllowed = wordFontAllowed,
            isPhraseTraining = isPhraseTraining, speechUnavailable = speechUnavailable,
            writingCharacter = question.writingHanzi?.let(writingCharacters::get), scrollState = scrollState,
            componentVocabulary = cards,
            keyboardWritingCharacters = writingCharacters,
            onKeyboardHint = {
                db.withAnswerTransaction {
                    db.getScheduledCardsByIds(listOf(question.card.id)).singleOrNull()?.let { current ->
                        val changed = ru.kuzmin.hanzi.training.writingHintResult(current)
                        db.saveScheduledCards(listOf(changed))
                        states = states + (changed.cardId to changed)
                    }
                }
            },
        )
        ExerciseResultLine(question, selected, writingCorrectCredit, isAdvancing, advanceError)
        ExerciseAssemblyFooter(question, selected, sentenceSlots, { sentenceSlots = it }) { answer ->
            selectAnswer(answer)
        }
        if (selected != null) Button(
            onClick = {
                if (isAdvancing) return@Button
                val ok = selected == question.correctAnswer
                if(correctionExerciseType != null) {
                    onCorrectionAnswer(question, ok, if (type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -2) 1 else writingCorrectCredit)
                    return@Button
                }
                val correctCredit = if (type == ExerciseType.WRITE_HANZI && ok || type == ExerciseType.KEYBOARD_PINYIN) writingCorrectCredit else 1
                val neutralWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -1
                val skippedWriting = type == ExerciseType.WRITE_HANZI && writingCorrectCredit == -2
                val requiresImmediateRetry = !ok && !neutralWriting && !skippedWriting && isWordDrill
                val now = clock.nowMillis()
                val stateBeforeAnswer = states
                val activeIdsBeforeAnswer = activeIds
                val roundBeforeAnswer = round
                val streakBeforeAnswer = correctStreak
                val typeBeforeAnswer = type
                val sequentialErrorsBeforeAnswer = sequentialHadErrors
                val wasCyclePhraseDebt = closingCyclePhraseDebt
                val cyclePhrase = question.phrase.takeIf { usePhraseCycle || isPhraseTraining }
                val nextSentenceRetryPhraseId = when {
                    isPhraseTraining && (!ok || sequentialErrorsBeforeAnswer) -> question.phrase?.id
                    !ok && requiresImmediateRetry && (typeBeforeAnswer.isAssemblyExercise() || typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE) -> question.phrase?.id
                    else -> null
                }
                val correctionAttempt = question.phrase?.id != null && sentenceRetryPhraseId == question.phrase.id
                val deferredBeforeAnswer = deferredFailedExercises
                val audioExercisesEnabled = soundEnabled && textToSpeech != null
                val answeredCard = question.card
                isAdvancing = true
                advanceError = null
                scope.launch {
                    try {
                        val advance = withContext(Dispatchers.IO) { db.withAnswerTransaction {
                            db.clearPendingCardFailure()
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
                                ?.let { db.recordConfusedChoice(it.id, schedulerConfig, now, if(typeBeforeAnswer.isContextExercise()) ExerciseType.HANZI_TO_TRANSLATION else typeBeforeAnswer) }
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
                                if (usePhraseCycle) return emptyList()
                                val translationError = typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION && !ok
                                fun underMatchingLimit(candidates: List<HanziCard>): List<HanziCard> {
                                    val counts = matchingCycleCorrectCounts(db.getScheduledCardsByIds(candidates.map { it.id }),
                                        schedulerConfig.correctAnswersPerCycle, now, schedulerConfig.reviewStartingCorrectAnswers)
                                    return candidates.filter { (counts[it.id] ?: 0) < 5 }
                                }
                                if (typeBeforeAnswer.isSequential) {
                                    val words = question.sequentialSteps.flatMap { it.options }.distinctBy { it.id }
                                    val required = underMatchingLimit(phraseMatchingRequiredCards(words, db.getLearnedWordIdsForPhraseMatching(words.map { it.id })))
                                    requiredPhraseWordIds = required.map { it.id }
                                    skippedPhraseWordIds = words.map { it.id } - requiredPhraseWordIds.toSet()
                                    if (required.isEmpty()) return emptyList()
                                    return balancedPhraseMatchingCards(required, unusedPhraseMatchingFillers(
                                        loadPhraseMatchingFillers(words.map { it.id }, activeIdsBeforeAnswer), words), pairCount=matchingTargetCount)
                                }
                                if (question.phrase == null || (!translationError &&
                                    (!matchWordsAfterPhrase || typeBeforeAnswer != ExerciseType.SENTENCE_ORDER || !shouldMatchAfterSentence(ok, correctionAttempt)))) return emptyList()
                                val task = checkNotNull(question.sentenceOrderTask)
                                val matchingWords = if (translationError) phraseWords(question.phrase, knownPhraseCards).orEmpty()
                                    else task.words + question.orderingTokens.map { it.substringAfter('|') }
                                val words = db.getPhraseMatchingCards(question.phrase, matchingWords, firstHskLevel, activeIdsBeforeAnswer.toSet(), languageCode)
                                val required = underMatchingLimit(phraseMatchingRequiredCards(words, db.getLearnedWordIdsForPhraseMatching(words.map { it.id })))
                                requiredPhraseWordIds = required.map { it.id }
                                skippedPhraseWordIds = (words.map { it.id } - required.map { it.id }.toSet())
                                if (required.isEmpty()) return emptyList()
                                return balancedPhraseMatchingCards(required, unusedPhraseMatchingFillers(
                                    loadPhraseMatchingFillers(words.map { it.id }, activeIdsBeforeAnswer), words), pairCount=matchingTargetCount)
                            }
                            val creditedPhraseCardIds = question.phrase?.let { phrase ->
                                if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER || typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE) {
                                    db.getSentenceOrderCreditedCardIds(phrase.id, checkNotNull(question.sentenceOrderTask).missingWords)
                                } else phrase.linkedCardIds.distinct()
                            }.orEmpty()
                            val phraseModeAnswer = isPhraseTraining && question.phrase != null
                            val cleanAssembly = ok && !sequentialErrorsBeforeAnswer &&
                                (typeBeforeAnswer==ExerciseType.SENTENCE_ORDER || typeBeforeAnswer.isSequential)
                            if (cyclePhrase != null) {
                                val testedIds = if (typeBeforeAnswer.isSequential) question.sequentialSteps.map { it.target.id }
                                    else if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER || typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE)
                                        creditedPhraseCardIds else listOf(answeredCard.id)
                                db.recordPhraseCycleCoverage(db.getScheduledCardsByIds(testedIds.distinct()))
                            }
                            question.phrase?.let { practicedPhrase ->
                                db.recordPhraseDrawingCycle(practicedPhrase.id, typeBeforeAnswer, cleanAssembly)
                                val task = question.sentenceOrderTask
                                if (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER && task != null) {
                                    if (!ok) {
                                        db.saveStudyValue("cycle-phrase-reset:${practicedPhrase.id}", now.toString())
                                        db.saveStudyValue("cycle-phrase-drawing:${practicedPhrase.id}", null)
                                    } else if (task.isFullAssembly && task.tokens.size - task.answerSize >= 5) {
                                        db.saveStudyValue("cycle-phrase-keyboard-ready:${practicedPhrase.id}", now.toString())
                                    }
                                }
                            }
                            val phraseRecognitionKey = "context-" + java.util.UUID.randomUUID().toString() +
                                "-anchor-" + rotationAnchorKey(answeredCard)
                            val chainDebtUpdates = if (cleanAssembly && typeBeforeAnswer.isSequential) {
                                val changed = db.getScheduledCardsByIds(sequentialNavigation.debtWords).mapNotNull { card ->
                                    scheduler.completeExerciseDebt(card,typeBeforeAnswer,now).takeIf { it != card }
                                }
                                db.saveScheduledCards(changed)
                                changed.associateBy { it.cardId }
                            } else emptyMap()
                            val timerUpdates = chainDebtUpdates + if (cleanAssembly) db.recordCleanPhraseRecognition(question,schedulerConfig,
                                now,phraseRecognitionKey,activeIdsBeforeAnswer.toSet()) else emptyMap()
                            val phraseBaseStates = stateBeforeAnswer+timerUpdates
                            val sharedContextPhraseCredit = !phraseModeAnswer && ok && !typeBeforeAnswer.isSequential &&
                                (typeBeforeAnswer.isContextExercise() || typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE) && question.phrase != null
                            if (typeBeforeAnswer.isContextExercise() || typeBeforeAnswer.isSequential || typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE)
                                question.phrase?.let { db.recordPhraseExerciseResult(it.id,typeBeforeAnswer,ok && !sequentialErrorsBeforeAnswer) }
                            if (phraseModeAnswer) {
                                val phrase = checkNotNull(question.phrase)
                                val phraseId = phrase.id
                                val attemptKey = phraseRecognitionKey
                                val phraseCorrect = ok && (!typeBeforeAnswer.isSequential || !sequentialErrorsBeforeAnswer)
                                db.saveStudyValue(phraseInterludeKey,
                                    if (phraseCorrect) null else "ready|$phraseId|${typeBeforeAnswer.name}")
                                db.recordPhraseTrainingAttempt(checkNotNull(localTrainingSetId), phraseCorrect, attemptKey)
                                if (!correctionAttempt) db.recordPhraseAnswer(phraseId, phraseCorrect)
                                if (keyboardEnabled) db.recordPhraseKeyboardRotation(phrase, typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE)
                                if (typeBeforeAnswer.isSequential) {
                                    if (phraseCorrect) {
                                        db.recordKeyboardAssemblySuccess(phraseId,now)
                                        if (keyboardEnabled) keyboardPhraseLevels.putIfAbsent(phraseId,1)
                                    }
                                    val nextQueue = advancePhraseQueue(phraseQueue, phraseCorrect, stateBeforeAnswer)
                                    return@withAnswerTransaction TrainingAdvance(phraseBaseStates, activeIdsBeforeAnswer,
                                        nextQueue.map { it.cardId }, typeBeforeAnswer,
                                        streakBeforeAnswer, deferredBeforeAnswer, phraseQueue = nextQueue)
                                }
                                val task = checkNotNull(question.sentenceOrderTask)
                                if (typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE) {
                                    db.recordKeyboardPhraseAnswer(phraseId,task.answerSize,task.words.size,ok)
                                    keyboardPhraseLevels[phraseId] = ru.kuzmin.hanzi.training.nextKeyboardGapCount(task.answerSize,task.words.size,ok)
                                } else {
                                    if (!correctionAttempt) db.recordSentenceOrderAnswer(phraseId, ok, task.isFullAssembly,
                                        task.words.size, task.difficultyLevel)
                                    else if (ok && task.isFullAssembly) db.confirmCorrectedFullAssembly(phraseId)
                                    if (ok && task.isFullAssembly && keyboardEnabled) keyboardPhraseLevels.putIfAbsent(phraseId,1)
                                }
                                // Only hidden words are evidence in a template exercise.
                                // An error in a dedicated phrase session resets only the phrase
                                // streak: it must not penalise any word card.
                                val updatedStates = if (ok && !correctionAttempt) {
                                    val linkedCardIds = creditedPhraseCardIds
                                    val storedStates = db.getScheduledCardsByIds(linkedCardIds).associateBy { it.cardId }
                                    val updatedCards = linkedCardIds.mapNotNull { cardId ->
                                        val previous = phraseBaseStates[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        when {
                                            previous.status == CardStatus.MASTERED -> previous
                                            previous.status == CardStatus.REVIEW_WAITING && previous.nextReviewAt > now -> previous
                                            else -> scheduler.answer(scheduler.prepareExerciseAnswer(scheduler.beginCycle(db.prepareConsolidation(previous)),typeBeforeAnswer,true), true, now)
                                        }
                                    }
                                    db.saveScheduledCards(updatedCards)
                                    linkedCardIds.forEach { cardId ->
                                        db.recordAnswer(cardId, true, correctCredit, typeBeforeAnswer.name, attemptKey)
                                    }
                                    phraseBaseStates + updatedCards.associateBy { it.cardId }
                                } else if (ok) {
                                    val closed = db.getScheduledCardsByIds(creditedPhraseCardIds).mapNotNull { previous ->
                                        scheduler.completeExerciseDebt(previous,typeBeforeAnswer,now).takeIf { it != previous }
                                    }
                                    db.saveScheduledCards(closed)
                                    phraseBaseStates + closed.associateBy { it.cardId }
                                } else phraseBaseStates
                                val refilledStates = refillAfterAnswer(stateBeforeAnswer, updatedStates)
                                val nextQueue = advancePhraseQueue(phraseQueue, ok, refilledStates)
                                return@withAnswerTransaction TrainingAdvance(
                                    states = refilledStates,
                                    activeIds = activeIdsBeforeAnswer,
                                    round = nextQueue.map { it.cardId },
                                    exerciseType = typeBeforeAnswer,
                                    correctStreak = streakBeforeAnswer,
                                    deferredFailedExercises = deferredBeforeAnswer,
                                    phraseQueue = nextQueue,
                                )
                            }
                            // Persist task-specific progress before testing completion gates.
                            db.recordToneProgress(question.card,question.toneSyllableIndex,question.toneGridLevel,ok,now)
                            if(typeBeforeAnswer == ExerciseType.WRITE_HANZI) question.writingHanzi?.let { written ->
                                writingCharacters[written]?.let { db.recordWritingResult(answeredCard.id,written,it.strokes.size,ok && !neutralWriting && !skippedWriting) }
                            }
                            if(typeBeforeAnswer == ExerciseType.KEYBOARD_PHRASE) question.phrase?.let { phrase ->
                                val task = checkNotNull(question.sentenceOrderTask)
                                db.recordKeyboardPhraseAnswer(phrase.id,task.answerSize,task.words.size,ok)
                                keyboardPhraseLevels[phrase.id] = ru.kuzmin.hanzi.training.nextKeyboardGapCount(task.answerSize,task.words.size,ok)
                                db.recordPhraseKeyboardRotation(phrase,true)
                            }
                            if(typeBeforeAnswer == ExerciseType.SENTENCE_ORDER) question.phrase?.let { phrase ->
                                val task = checkNotNull(question.sentenceOrderTask)
                                db.recordSentenceOrderAnswer(phrase.id,ok,task.isFullAssembly,task.words.size,task.difficultyLevel)
                                if(ok && task.isFullAssembly && keyboardEnabled) keyboardPhraseLevels.putIfAbsent(phrase.id,1)
                            }
                            if (ok && !sequentialErrorsBeforeAnswer && (typeBeforeAnswer == ExerciseType.SENTENCE_ORDER || typeBeforeAnswer.isSequential)) {
                                question.phrase?.let { phrase ->
                                    if (keyboardEnabled) db.recordPhraseKeyboardRotation(phrase,false)
                                    db.recordAssemblySuccess(phrase.id, now)
                                    if(typeBeforeAnswer.isSequential) {
                                        db.recordKeyboardAssemblySuccess(phrase.id,now)
                                        if(keyboardEnabled) keyboardPhraseLevels.putIfAbsent(phrase.id,1)
                                    }
                                    db.recordAssemblyCycleSuccess(answeredCard, assemblyQuestionCycle, phrase)
                                    assemblySuccessTimes[phraseContentKey(phrase.content)] = now
                                }
                            }
                            var sharedContextUpdatedCards = emptyList<ru.kuzmin.hanzi.training.ScheduledCard>()
                            var sharedContextCreditedCardIds = emptyList<Long>()
                            val updated = when {
                                sharedContextPhraseCredit && !(isWordDrill && stateBeforeAnswer.getValue(answeredCard.id).status != CardStatus.LEARNING) -> {
                                    sharedContextCreditedCardIds = creditedPhraseCardIds
                                    val storedStates = db.getScheduledCardsByIds(sharedContextCreditedCardIds).associateBy { it.cardId }
                                    // Credit other words first so completion sees their new learned states.
                                    sharedContextUpdatedCards = sharedContextCreditedCardIds.sortedBy { it == answeredCard.id }.mapNotNull { cardId ->
                                        val previous = phraseBaseStates[cardId] ?: storedStates[cardId]
                                            ?: return@mapNotNull null
                                        val prepared = db.prepareConsolidation(previous)
                                        val credited = if (typeBeforeAnswer == ExerciseType.SENTENCE_TRANSLATION) scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(prepared,typeBeforeAnswer,true), true, now)
                                        else scheduler.answerSharedPhraseWord(prepared, now) { active ->
                                            if (cardId == answeredCard.id) db.answerIndividual(scheduler,active,true,now,typeBeforeAnswer)
                                            else scheduler.answer(scheduler.prepareExerciseAnswer(active,typeBeforeAnswer,true), true, now)
                                        }
                                        val result = if (cardId == answeredCard.id) credited.copy(reviewFirstPending = false) else credited
                                        db.saveScheduledCards(listOf(result))
                                        result
                                    }
                                    sharedContextUpdatedCards.firstOrNull { it.cardId == answeredCard.id }
                                        ?: stateBeforeAnswer.getValue(answeredCard.id)
                                }
                                else -> db.calculateCardAnswer(scheduler,phraseBaseStates.getValue(answeredCard.id), ok, now, typeBeforeAnswer,
                                    if(neutralWriting) -1 else correctCredit, if(isWordDrill) CardAnswerMode.EXTRA_SERIES else CardAnswerMode.ORDINARY)
                            }
                            var nextStates = if (sharedContextPhraseCredit) {
                                statesWithConfusion + timerUpdates + sharedContextUpdatedCards.associateBy { it.cardId }
                            } else statesWithConfusion + timerUpdates + (updated.cardId to updated)
                            db.saveScheduledCards(
                                when {
                                    sharedContextPhraseCredit -> emptyList()
                                    else -> listOf(updated)
                                },
                            )
                            if (!ok && typeBeforeAnswer in updated.exerciseDebts) question.phrase?.let { db.recordDebtPhrase(answeredCard,typeBeforeAnswer,it.content) }
                            if (!neutralWriting && !typeBeforeAnswer.isSequential) {
                                if (sharedContextPhraseCredit) {
                                    val attemptKey = phraseRecognitionKey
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
                            if (typeBeforeAnswer.isSequential) question.phrase?.let { db.recordPhraseAnswer(it.id, !sequentialErrorsBeforeAnswer) }
                            if (ru.kuzmin.hanzi.training.groupedDebtEvent(typeBeforeAnswer)) {
                                val successful = when {
                                    typeBeforeAnswer.isSequential -> sequentialNavigation.balanceEvents.filter { it.correct }.map { it.left }.toSet()
                                    ok -> sharedContextCreditedCardIds.toSet().ifEmpty { setOf(answeredCard.id) }
                                    else -> emptySet()
                                }
                                if (successful.isNotEmpty()) db.recordDebtScenarioSuccess(successful)
                            }
                            // Tracing loses one cycle credit without recording an error,
                            // and makes the next writing task easier by one missing stroke.

                            nextStates = refillAfterAnswer(stateBeforeAnswer, nextStates)
                            if (!isWordDrill && !isPhraseTraining && !voluntaryReview) {
                                val queue = db.loadDeferredDrillQueue()
                                if (queue.ordinary.isNotEmpty()) {
                                    val retryStates = db.getScheduledCardsByIds(queue.ordinary.map { it.cardId })
                                    val learned = learnedMatchingWordIds(retryStates, now)
                                    val next = if (typeBeforeAnswer.isSequential)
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
                            } else if (updated.status != CardStatus.LEARNING || updated.difficultUntil > now || sharedActiveCardFinished ||
                                db.loadDeferredDrillQueue().ordinary.any { it.remainingAnswers == 0 } ||
                                activeIdsBeforeAnswer.any { nextStates[it]?.let { s -> s.status != CardStatus.LEARNING || s.difficultUntil > now } == true }) {
                                val stack = buildAllowedStack(nextStates.values, now)
                                nextStates = nextStates + stack.associateBy { it.cardId }
                                db.saveScheduledCards(stack)
                                stack.map { it.cardId }
                            } else {
                                activeIdsBeforeAnswer
                            }

                            val nextCards = loadQueueCards(nextActiveIds)
                            if (!isWordDrill && !isPhraseTraining && !voluntaryReview) {
                                val involved = (listOf(answeredCard.id) + question.optionCards.values.map { it.id } +
                                    question.sequentialSteps.flatMap { step -> step.options.map { it.id } + step.target.id } +
                                    question.phrase?.linkedCardIds.orEmpty() +
                                    question.orderingTokens.flatMap { db.findCardsByHanzi(it.substringAfter('|')).map { card -> card.id } }).toSet()
                                debtPriority.finished(involved)
                                if (ok && !neutralWriting && !skippedWriting)
                                    nextStates.forEach { (id, after) ->
                                        debtPriority.earned(stateBeforeAnswer[id], after, group = question.phrase != null)
                                    }
                            }
                            val baseNextRound = if (isWordDrill) db.loadDeferredDrillQueue().seriesIds ?: roundBeforeAnswer.drop(1)
                                else nextStackRound(roundBeforeAnswer.drop(1),nextActiveIds,
                                    answeredCard.id,answeredCard.id.takeIf { requiresImmediateRetry },nextStates)
                            // A wrong answer deliberately repeats the same phrase immediately.
                            val readyRetry: Long? = null
                            val retryRound = sessionController.prioritizeRetry(baseNextRound,readyRetry.takeUnless { requiresImmediateRetry })
                            val nextRound = if (requiresImmediateRetry || isWordDrill || isPhraseTraining || voluntaryReview) retryRound
                                else scenarioRound(retryRound,nextActiveIds,answeredCard.id)
                            val nextStreak = if (neutralWriting) streakBeforeAnswer else if (ok) streakBeforeAnswer + correctCredit else 0
                            val nextCard = nextRound.firstOrNull()?.let { id -> nextCards.firstOrNull { it.id == id } }
                            val deferredAfterAnswer = deferredBeforeAnswer.toMutableMap()
                            if (ok && typeBeforeAnswer.isAssemblyExercise()) deferredAfterAnswer.remove(answeredCard.id)
                            if (!isWordDrill && requiresImmediateRetry) deferredAfterAnswer[answeredCard.id] = typeBeforeAnswer
                            nextCard?.takeUnless { requiresImmediateRetry && it.id==answeredCard.id }
                                ?.let { deferredAfterAnswer.remove(it.id) }
                            val nextVocabulary = wordVocabulary(nextActiveIds,nextStates)
                            val availableContext = availableContextExercises(nextCard, contextPhrasePool, nextVocabulary)
                            val nextRepeat = if (isWordDrill) db.loadDeferredDrillQueue().active.firstOrNull()
                                ?.takeIf { it.cardId == nextCard?.id }?.exerciseType else null
                            val nextType = if (nextRepeat != null) nextRepeat else if (isPhraseTraining) ExerciseType.SENTENCE_ORDER else if (requiresImmediateRetry && typeBeforeAnswer.isAssemblyExercise()) typeBeforeAnswer else if (readyRetry != null && readyRetry == nextCard?.id) ExerciseType.HANZI_TO_TRANSLATION else {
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
                        if (!ok) includeFailedWordsInStack()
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
                        if(typeBeforeAnswer.isSequential) processingSequentialPhrase=false
                        if (usePhraseCycle) {
                            previousBlockType = typeBeforeAnswer
                            phraseCycleRotation.record(typeBeforeAnswer, listOf(answeredCard.id))
                            closingCyclePhraseDebt = false
                            if (cyclePhrase != null) runPhraseWordCycle(cyclePhrase, knownPhraseCards) { words ->
                                if (wasCyclePhraseDebt) resumePhraseCycle()
                                else afterCycleWords(words, true) { field -> afterCycleDebts(words, field) }
                            }
                        } else if (isPhraseTraining && cyclePhrase != null) {
                            val retryType = typeBeforeAnswer.takeIf { !ok || sequentialErrorsBeforeAnswer }
                            phraseCycleRotation.record(typeBeforeAnswer, listOf(answeredCard.id))
                            previousBlockType = typeBeforeAnswer
                            runPhraseWordCycle(cyclePhrase, knownPhraseCards) { words ->
                                afterCycleWords(words, matchWordsAfterPhrase && !(correctionAttempt && ok)) { field ->
                                    finishDedicatedPhraseCycle(words, field, retryType)
                                }
                            }
                        }
                        if (!isWordDrill && !voluntaryReview && db.firstLearningWritingQueue().isNotEmpty())
                            showLearnedWriting = true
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
            modifier = Modifier.fillMaxWidth().then(if (fixedWordChoices || type.isSequential) Modifier.height(48.dp) else Modifier).testTag("training.next"),
        ) { Text(if (isPhraseTraining || type.isSequential) tr("Далее", "Next") else "Следующая карточка") }
        else if (type.isSequential && sequentialNavigation.solved.value) {
            Button(onClick = {
                if (sequentialNavigation.next(question.sequentialSteps.lastIndex)) {
                    retainedQuestion = question
                    selected = question.correctAnswer
                }
            },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sentence.steps.next")) {
                Text(tr("Далее", "Next"))
            }
        } else if (fixedWordChoices || type.isSequential) Spacer(Modifier.height(48.dp))
        }
    }
}
