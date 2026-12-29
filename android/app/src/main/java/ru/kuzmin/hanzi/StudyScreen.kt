package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.*

internal data class StudyVoice(val initialized: Boolean, val available: Boolean, val speak: (String) -> Unit)

@Composable
internal fun rememberStudyVoice(enabled: Boolean, warmup: Boolean): StudyVoice {
    val speech = rememberChineseSpeech()
    return StudyVoice(speech.initialized, enabled && speech.engine!=null) { text ->
        if(enabled) speech.speak(text,warmup)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyScreen(db: HanziDatabase, set: CardSet, settings: TrainingSettings, mode: String,
    types: List<ExerciseType>, family: String = "", onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf(true) }
    val voice = rememberStudyVoice(sound,settings.speechWarmupEnabled)
    var controller by remember { mutableStateOf<StudyController?>(null) }
    var snapshot by remember { mutableStateOf<StudySession?>(null) }
    var question by remember { mutableStateOf<TrainingQuestion?>(null) }
    var questionRevision by remember { mutableIntStateOf(0) }
    var boardCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var boardStates by remember { mutableStateOf(emptyList<ScheduledCard>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var slots by remember { mutableStateOf(SentenceSlots()) }
    var credit by remember { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(true) }
    var savingAnswer by remember { mutableStateOf(false) }
    var answerSaved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var postMatchDebtIds by remember { mutableStateOf(emptyList<Long>()) }
    var showLearnedWriting by remember { mutableStateOf(false) }
    var learnedWritingRevision by remember { mutableIntStateOf(0) }
    var afterLearnedWriting by remember { mutableStateOf<(() -> Unit)?>(null) }
    suspend fun load() {
        val c = controller ?: return
        val loaded = withContext(Dispatchers.IO) {
            val q = c.question(voice.available)
            Triple(q,c.boardCards(),c.session)
        }
        question=loaded.first; boardCards=loaded.second; snapshot=loaded.third; questionRevision++
        boardStates=withContext(Dispatchers.IO) { db.getScheduledCardsByIds(boardCards.map { it.id }) }
        selected=null; slots=SentenceSlots(); credit=1; answerSaved=false; busy=false
    }
    LaunchedEffect(set.id,mode,types,family,voice.initialized) {
        if(!voice.initialized) return@LaunchedEffect
        try {
            if(controller==null) controller=withContext(Dispatchers.IO) { StudyController(db,context,set,settings,mode,types,family) }
            load()
        } catch(e: Exception) { error=e.message; busy=false }
    }
    LaunchedEffect(question,snapshot?.revision) {
        question?.let { if(it.type.isSpokenPinyinPrompt() || it.type in listOf(ExerciseType.AUDIO_TO_HANZI,ExerciseType.AUDIO_TO_TRANSLATION) ||
            it.writingPromptSource==WritingPromptSource.AUDIO) voice.speak(it.card.hanzi) }
    }
    fun perform(block: suspend (StudyController) -> Unit) {
        if(busy) return
        busy=true; error=null
        scope.launch {
            try { controller?.let { c -> withContext(Dispatchers.IO) { block(c) }; load() } }
            catch(e: Exception) { error=e.message; busy=false }
        }
    }
    fun submit(label: String, writingCredit: Int = 1) {
        if(savingAnswer || answerSaved) return
        val q = question ?: return
        val c = controller ?: return
        selected=label; credit=writingCredit; savingAnswer=true; error=null
        val chosen = slots.chosen
        c.selectedLabel=label
        scope.launch {
            try {
                withContext(Dispatchers.IO) { c.commit(label==q.correctAnswer,chosen,writingCredit) }
                snapshot=c.session
                answerSaved=true
            } catch(e: Exception) { error="Ответ не сохранён: ${e.message}" }
            savingAnswer=false
        }
    }
    fun continueAfterLearnedWriting(continuation: () -> Unit) {
        if (db.firstLearningWritingQueue().isEmpty()) continuation() else {
            afterLearnedWriting = continuation
            showLearnedWriting = true
        }
    }
    val c = controller
    val state = snapshot
    val title = when {
        mode=="repair" -> "Проверка и проработка"
        mode=="family" -> "Общий иероглиф: $family"
        mode.startsWith("grammar:") -> GRAMMAR_PATTERNS.firstOrNull { it.id==mode.substringAfter(':') }?.title ?: "Грамматика"
        else -> "Выбранные виды упражнений"
    }
    fun studySeries(session: StudySession): ProgressPanel {
        val program=session.program
        if(program.repairs.isNotEmpty()) {
            val remaining=program.repairs.sumOf { (it.order.size-it.step).coerceAtLeast(0) }
            val total=program.repairs.sumOf { it.order.size }
            val detail="Карточек в локальной проработке: ${program.repairs.size}\n"+
                "Основные задания идут вперемешку. Связанные фразы и последующие сопоставления выполняются между ними. Ошибки изменяют план.\n"+
                "Верхняя очередь: ${program.rootIndex} / ${program.roots.size} карточек завершено."
            return if(program.repairs.any { it.order.isEmpty() }) ProgressPanel("${program.repairs.size}к.","Пересчёт проработки",detail)
                else remainingSeriesPanel(remaining,total,"Локальная проработка",detail)
        }
        return ProgressPanel("${program.rootIndex}/${program.roots.size}",title,
            "Карточек завершено: ${program.rootIndex}\nВсего в проходе: ${program.roots.size}\n"+
                "Осталось: ${(program.roots.size-program.rootIndex).coerceAtLeast(0)}\n"+
                "Текущая карточка может включать несколько видов упражнений. Дополнительная проработка ошибок завершается до перехода к следующей карточке.")
    }
    val pendingLearnedWriting = remember(showLearnedWriting, learnedWritingRevision) {
        if (showLearnedWriting) db.firstLearningWritingQueue().firstOrNull() else null
    }
    if (pendingLearnedWriting != null) {
        val writingCharacters = remember { loadWritingCharacters(context).associateBy { it.hanzi } }
        LearnedWordWritingPractice(db, pendingLearnedWriting, writingCharacters, learnedWritingRevision,
            voice.available, voice.speak, onBack, settings.hanziFontMode) {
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
    if (postMatchDebtIds.isNotEmpty()) {
        val debtId = postMatchDebtIds.first()
        val debtCard = remember(debtId) { db.getCardsByIds(listOf(debtId)).firstOrNull() }
        val debtState = remember(debtId) { db.getScheduledCardsByIds(listOf(debtId)).firstOrNull() }
        fun nextDebt() {
            postMatchDebtIds = postMatchDebtIds.drop(1)
            if (postMatchDebtIds.isEmpty()) perform { it.nextBoard() }
        }
        if (debtCard == null || debtState == null || debtState.status != CardStatus.LEARNING || debtState.exerciseDebts.isEmpty()) {
            LaunchedEffect(debtId) { nextDebt() }
        } else {
            val config = SchedulerConfig(workingStackSize = settings.workingStackSize,
                correctAnswersPerCycle = settings.wordCorrectAnswersRequired,
                reviewStartingCorrectAnswers = settings.reviewStartingCorrectAnswers,
                initialIntervalMillis = settings.minReviewIntervalMillis, minIntervalMillis = settings.minReviewIntervalMillis)
            val scheduler = CardScheduler(config)
            val requested = debtState.exerciseDebts.first()
            val writable = remember { loadWritingCharacters(context).mapTo(hashSetOf()) { it.hanzi } }
            val vocabulary = (boardCards + debtCard).distinctBy { it.id }
            val debtType = if (!requested.descriptor.contextual && requested.descriptor.form in setOf(ExerciseForm.CHOICE, ExerciseForm.TONES, ExerciseForm.KEYBOARD) &&
                requested != ExerciseType.KEYBOARD_PHRASE && structurallyAvailable(requested,debtCard,voice.available,writable) &&
                isUnambiguousExercise(debtCard,vocabulary,requested)) requested else ExerciseType.HANZI_TO_TRANSLATION
            key(debtId) {
                Training(vocabulary, listOf(debtState), settings.firstLearningHskLevel, null, null, set.name,
                    LocalTrainingMode.WORDS, false, emptyList(), PhraseVocabulary(emptyList()), config,
                    settings.phraseCorrectAnswersRequired, settings.autoPronounce, db.getApplicationLanguage().code,
                    db, SystemTrainingClock, onBack, {}, matchWordsAfterPhrase = false, wordExercisesAfterMatching = false,
                    wordDrillIds = listOf(debtId), hanziFontMode = settings.hanziFontMode, correctionExerciseType = debtType,
                    onCorrectionAnswer = { answer, correct, _ ->
                        val now = System.currentTimeMillis()
                        db.withAnswerTransaction {
                            db.clearPendingCardFailure()
                            val old = db.getScheduledCardsByIds(listOf(debtId)).single()
                            val updated = db.calculateCardAnswer(scheduler,old,correct,now,answer.type,mode=CardAnswerMode.CORRECTION)
                            db.saveScheduledCards(listOf(updated))
                            db.recordToneProgress(answer.card,answer.toneSyllableIndex,answer.toneGridLevel,correct,now)
                            db.recordAnswer(debtId,correct,exerciseType=answer.type.name,answeredAt=now)
                        }
                        continueAfterLearnedWriting { nextDebt() }
                    })
            }
        }
        return
    }
    if(state?.board!=null && c!=null) {
        Column(Modifier.fillMaxSize()) {
            WordMatchingExercise(boardCards,state.program.currentId,state.board,voice.available,{ sound=!sound },voice.speak,onBack,{},
                onPair={ a,b,after ->
                    withContext(Dispatchers.IO) { c.pair(a,b,after,c.boardPinyin()) }
                    snapshot=c.session
                    boardStates=withContext(Dispatchers.IO) { db.getScheduledCardsByIds(boardCards.map { it.id }) }
                    true
                }, onNext={ continueAfterLearnedWriting {
                    val candidates = (db.loadDebtScenarios().entries.map { it.cardId } +
                        db.readTrainingReviewList(false).map { it.cardId }).distinct()
                    val eligible = db.getScheduledCardsByIds(candidates).filter {
                        it.status == CardStatus.LEARNING && it.difficultUntil == 0L && it.exerciseDebts.isNotEmpty()
                    }.mapTo(hashSetOf()) { it.cardId }
                    postMatchDebtIds = (state.board.displayIds + candidates).distinct().filter { it in eligible }.take(3)
                    if (postMatchDebtIds.isEmpty()) perform { it.nextBoard() }
                } }, onUnavailable={ error="Недостаточно однозначных знакомых слов" },
                requiredIds=state.board.wordOrder, pinyinMode=c.boardPinyin(), hanziFontMode=settings.hanziFontMode,
                correctCounts=matchingCycleCorrectCounts(boardStates,settings.wordCorrectAnswersRequired,System.currentTimeMillis(),settings.reviewStartingCorrectAnswers),
                scheduledStates=boardStates.associateBy { it.cardId },
                learnedIds=learnedMatchingWordIds(boardStates,System.currentTimeMillis()),aiTemplates=settings.aiPromptTemplates,
                correctAnswersRequired=settings.wordCorrectAnswersRequired, database=db,heading=title,
                reviewStartingCorrectAnswers=settings.reviewStartingCorrectAnswers,
                headerPanels={ board,_ -> ExercisePanels(ProgressPanel("${board.matched.size}/${board.wordOrder.size}","Сопоставление",
                    "Найдено пар: ${board.matched.size}\nВсего пар: ${board.wordOrder.size}\n"+
                        "Верный ответ изменяет прогресс соответствующей карточки. Ошибка относится только к двум выбранным карточкам."),studySeries(snapshot ?: state)) })
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp).testTag("study.screen")) {
        val qForHeader=question
        val status=if(qForHeader==null) EmptyStatusPanel else if(mode.startsWith("grammar:") && qForHeader.phrase!=null)
            rememberPhraseStatusPanel(db,qForHeader,listOf(state?.revision,answerSaved))
        else rememberCardProgressPanel(db,qForHeader,listOf(state?.revision,answerSaved),
            SchedulerConfig(correctAnswersPerCycle=settings.wordCorrectAnswersRequired,
                reviewStartingCorrectAnswers=settings.reviewStartingCorrectAnswers,
                initialIntervalMillis=settings.minReviewIntervalMillis,minIntervalMillis=settings.minReviewIntervalMillis),System.currentTimeMillis())
        ExerciseHeader(onBack,ExercisePanels(status,state?.let(::studySeries) ?: LoadingProgressPanel)) {
            if(selected!=null && question!=null) ExerciseCommentButton(settings.aiPromptTemplates,
                answerContext={ aiAnswerContext(checkNotNull(question),selected,slots.chosen,credit) }) { aiExerciseExpressions(checkNotNull(question)) }
            TextButton(onClick={ sound=!sound },modifier=Modifier.size(34.dp),contentPadding=PaddingValues(0.dp)) { Text(if(sound) "🔊" else "🔇") }
        }
        Text(title,style=MaterialTheme.typography.titleMedium)
        if(error!=null) {
            Text(error!!,color=MaterialTheme.colorScheme.error)
            if(selected==null) OutlinedButton(onClick={ perform { } }) { Text("Повторить подготовку") }
        }
        if(busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.weight(1f)); return@Column }
        if(state?.program?.complete==true && selected==null) {
            Spacer(Modifier.weight(1f))
            Text(if(state.revision==0L) "Нет доступных заданий выбранного вида. Сначала начните изучение слов в словаре." else "Тренировка завершена")
            Button(onClick=onBack,modifier=Modifier.fillMaxWidth()) { Text("К словарю") }
            Spacer(Modifier.weight(1f)); return@Column
        }
        val q = question ?: return@Column
        val handwritten = remember(q) { handwrittenHanzi(settings.hanziFontMode,q.card.correctAnswers>0,kotlin.random.Random.nextBoolean()) }
        val font = if(handwritten) HandwrittenHanziFont else androidx.compose.ui.text.font.FontFamily.Default
        key(questionRevision) {
            ExerciseAnswerBody(q,selected,slots,{ slots=it },onAnswer={ submit(it) },
                pronounce=voice.speak,soundEnabled=voice.available,
                wordFont=font,handwrittenWord=handwritten,wordFontAllowed=q.type!=ExerciseType.WRITE_HANZI && q.phrase==null,
                isPhraseTraining=mode.startsWith("grammar:"),
                writingCharacter=c?.writingCharacter(q),
                onWritingCompleted={ submit(if(it>0) q.correctAnswer else "__writing__",it) })
        }
        ExerciseResultLine(q,selected,credit)
        if(selected!=null) Button(onClick={ if(answerSaved) continueAfterLearnedWriting { perform { } } else submit(checkNotNull(selected),credit) },
            enabled=!savingAnswer,modifier=Modifier.fillMaxWidth().height(48.dp)) {
            Text(if(savingAnswer) "Сохранение…" else if(answerSaved) "Далее" else "Сохранить ответ")
        }
        else if(q.sentenceOrderTask!=null) ExerciseAssemblyFooter(q,selected,slots,{ slots=it }) { submit(it) }
        else Spacer(Modifier.height(48.dp))
    }
}
