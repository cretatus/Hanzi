package ru.kuzmin.hanzi

import android.speech.tts.TextToSpeech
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
import java.util.Locale

internal data class StudyVoice(val initialized: Boolean, val available: Boolean, val speak: (String) -> Unit)

@Composable
internal fun rememberStudyVoice(enabled: Boolean, warmup: Boolean): StudyVoice {
    val context = LocalContext.current
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var initialized by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        var candidate: TextToSpeech? = null
        candidate = TextToSpeech(context) { status ->
            if(status==TextToSpeech.SUCCESS) {
                val code = candidate?.setLanguage(Locale.SIMPLIFIED_CHINESE) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if(code>=0) engine=candidate
            }
            initialized=true
        }
        onDispose { candidate?.stop(); candidate?.shutdown() }
    }
    return StudyVoice(initialized, enabled && engine!=null) { text ->
        if(enabled) engine?.let { speakChinese(it,text,warmup,"study-${System.nanoTime()}") }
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
    var boardCards by remember { mutableStateOf(emptyList<HanziCard>()) }
    var boardStates by remember { mutableStateOf(emptyList<ScheduledCard>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var slots by remember { mutableStateOf(SentenceSlots()) }
    var credit by remember { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(true) }
    var savingAnswer by remember { mutableStateOf(false) }
    var answerSaved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun load() {
        val c = controller ?: return
        val loaded = withContext(Dispatchers.IO) {
            val q = c.question(voice.available)
            Triple(q,c.boardCards(),c.session)
        }
        question=loaded.first; boardCards=loaded.second; snapshot=loaded.third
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
                answerSaved=true
            } catch(e: Exception) { error="Ответ не сохранён: ${e.message}" }
            savingAnswer=false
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
    if(state?.board!=null && c!=null) {
        Column(Modifier.fillMaxSize()) {
            Text("$title · карточка ${state.program.rootIndex+1}/${state.program.roots.size}", modifier=Modifier.padding(horizontal=16.dp))
            WordMatchingExercise(boardCards,state.program.currentId,state.board,voice.available,{ sound=!sound },voice.speak,onBack,{},
                onPair={ a,b,after ->
                    withContext(Dispatchers.IO) { c.pair(a,b,after,c.boardPinyin()) }
                    snapshot=c.session
                    boardStates=withContext(Dispatchers.IO) { db.getScheduledCardsByIds(boardCards.map { it.id }) }
                    true
                }, onNext={ perform { it.nextBoard() } }, onUnavailable={ error="Недостаточно однозначных знакомых слов" },
                requiredIds=state.board.wordOrder, pinyinMode=c.boardPinyin(), hanziFontMode=settings.hanziFontMode,
                correctCounts=matchingCycleCorrectCounts(boardStates,settings.wordCorrectAnswersRequired,System.currentTimeMillis(),settings.reviewStartingCorrectAnswers),
                learnedIds=learnedMatchingWordIds(boardStates,System.currentTimeMillis()),aiTemplates=settings.aiPromptTemplates,
                correctAnswersRequired=settings.wordCorrectAnswersRequired, database=db)
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp).testTag("study.screen")) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            OutlinedButton(onClick=onBack) { Text("‹ Назад") }
            if(selected!=null && question!=null) ExerciseCommentButton(settings.aiPromptTemplates,
                answerContext={ aiAnswerContext(checkNotNull(question),selected,slots.chosen,credit) }) { aiExerciseExpressions(checkNotNull(question)) }
            TextButton(onClick={ sound=!sound }) { Text(if(sound) "🔊" else "🔇") }
        }
        question?.let { CardMasteryCounter(db, it.card.id, state?.revision, it, selected, credit, answerSaved) }
        Text(title,style=MaterialTheme.typography.titleMedium)
        if(state!=null) Text(if(state.program.repairs.isEmpty()) "Проверено: ${state.program.rootIndex}/${state.program.roots.size}" else
            "Проработка: ${state.program.repairs.size} карт. · " + state.program.repairs.first().let {
                if(it.step>=it.order.size) "закрепление" else "этап ${it.step+1}/${it.order.size}"
            },style=MaterialTheme.typography.bodySmall)
        if(error!=null) {
            Text(error!!,color=MaterialTheme.colorScheme.error)
            if(selected==null) OutlinedButton(onClick={ perform { } }) { Text("Повторить подготовку") }
        }
        if(busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.weight(1f)); return@Column }
        if(state?.program?.complete==true) {
            Spacer(Modifier.weight(1f))
            Text(if(state.revision==0L) "Нет доступных заданий выбранного вида. Сначала начните изучение слов в словаре." else "Тренировка завершена")
            Button(onClick=onBack,modifier=Modifier.fillMaxWidth()) { Text("К словарю") }
            Spacer(Modifier.weight(1f)); return@Column
        }
        val q = question ?: return@Column
        val handwritten = remember(q) { handwrittenHanzi(settings.hanziFontMode,q.card.correctAnswers>0,kotlin.random.Random.nextBoolean()) }
        val font = if(handwritten) HandwrittenHanziFont else androidx.compose.ui.text.font.FontFamily.Default
        if(q.options.isNotEmpty()) FixedWordChoiceBody(q,selected,q.card,font,handwritten,voice.available,
            onAnswer={ submit(it) },pronounce=voice.speak,modifier=Modifier.weight(1f).fillMaxWidth())
        else if(q.type==ExerciseType.WRITE_HANZI) {
            c?.writingCharacter(q)?.let { char -> StudyWritingExercise(q,char,state?.revision ?: 0,voice.available,voice.speak,
                Modifier.weight(1f),onCompleted={ submit(if(it>0) q.correctAnswer else "__writing__",it) }) }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(q.question,fontSize=22.sp,modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                val task = q.sentenceOrderTask
                if(task!=null) {
                    if(selected!=null) {
                        Card(Modifier.fillMaxWidth().padding(vertical=14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)) {
                            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                if(!mode.startsWith("grammar:")) {
                                    Text(q.card.hanzi,fontSize=28.sp); Text(q.card.pinyin); Text(q.card.translation)
                                    HorizontalDivider(Modifier.padding(vertical=6.dp))
                                }
                                Row {
                                    Text("Фраза",modifier=Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                                    TextButton(onClick={ voice.speak(q.phrase?.content.orEmpty()) },enabled=voice.available) { Text("🔊 Повторить предложение") }
                                }
                                Text(q.phrase?.content.orEmpty(),fontSize=20.sp)
                                Text(q.phrase?.pinyin.orEmpty(),style=MaterialTheme.typography.bodySmall)
                                Text(q.phrase?.translation.orEmpty(),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    SentenceAssemblyContent(q,slots,selected,{ slots=it },voice.speak)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(32.dp)) {
            selected?.let { Text(if(it==q.correctAnswer) "Верно" else if(credit<0) "С подсказкой / пропущено" else "Неверно",
                color=if(it==q.correctAnswer) androidx.compose.ui.graphics.Color(0xFF18733B) else MaterialTheme.colorScheme.error) }
        }
        if(selected!=null) Button(onClick={ if(answerSaved) perform { } else submit(checkNotNull(selected),credit) },
            enabled=!savingAnswer,modifier=Modifier.fillMaxWidth().height(48.dp)) {
            Text(if(savingAnswer) "Сохранение…" else if(answerSaved) "Далее" else "Сохранить ответ")
        }
        else if(q.sentenceOrderTask!=null) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={ slots=slots.undo() },modifier=Modifier.weight(1f)) { Text("Убрать последнее") }
            Button(onClick={ submit(if(q.sentenceOrderTask.isCorrect(slots.chosen)) q.correctAnswer else "__error__") },
                enabled=slots.chosen.size==q.orderingAnswerSize,modifier=Modifier.weight(1f)) { Text("Проверить") }
        } else Spacer(Modifier.height(48.dp))
    }
}

@Composable
internal fun StudyWritingExercise(question: TrainingQuestion,character: WritingCharacter,revision: Long,
    sound: Boolean,pronounce: (String)->Unit,modifier: Modifier=Modifier,onCompleted: (Int)->Unit) {
    Text(ExerciseType.WRITE_HANZI.prompt,style=MaterialTheme.typography.titleMedium)
    if(question.writingPromptSource==WritingPromptSource.AUDIO) OutlinedButton(onClick={ pronounce(question.card.hanzi) },
        enabled=sound,modifier=Modifier.testTag("study.writing.replay")) { Text("🔊 Прослушать слово") }
    else Text(question.question,style=MaterialTheme.typography.headlineMedium)
    if(question.writingCharacterTotal>1) Text("Иероглиф ${question.writingCharacterIndex+1} из ${question.writingCharacterTotal}",
        style=MaterialTheme.typography.bodySmall)
    Text("Черт для дорисовки: ${question.writingRequiredTailStrokes.coerceIn(1,character.strokes.size)}",
        style=MaterialTheme.typography.titleMedium,modifier=Modifier.testTag("study.writing.strokeCount"))
    key(question.card.id,character.hanzi,revision) {
        WritingAnswerField(character,question.writingRequiredTailStrokes,modifier,onCompleted)
    }
}
