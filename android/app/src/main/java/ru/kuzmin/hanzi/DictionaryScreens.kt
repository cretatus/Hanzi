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
internal fun SetPage(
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

internal fun CardSet.isSystemSet() = name.matches(Regex("HSK-[1-6]")) || name == "Extra"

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
internal fun CardsPage(cards: List<HanziCard>, schedules: Map<Long, ru.kuzmin.hanzi.training.ScheduledCard>, clock: ru.kuzmin.hanzi.training.TrainingClock, readOnly: Boolean, onBack: () -> Unit, onEdit: (HanziCard) -> Unit, onDelete: (HanziCard) -> Unit, onAdd: () -> Unit, onInfo: (HanziCard) -> Unit, db: HanziDatabase, globalBrowse: Boolean = false) {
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
internal fun CardInfoDialog(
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
    recentExercises: List<CardExerciseHistoryItem>? = null,
    showCardContent: Boolean = !safeForExercise,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val voice = rememberChineseSpeech()
    var showSpeechHelp by remember { mutableStateOf(false) }
    var reviewMenuOpen by remember { mutableStateOf(false) }
    fun pronounce(text: String) {
        if (!voice.speak(text, speechWarmupEnabled)) showSpeechHelp = true
    }
    val schedule = details.schedule
    val queueStatus = when (schedule.status) {
        CardStatus.NEW -> tr("Ещё не взята в ротацию", "Not yet in rotation")
        CardStatus.LEARNING -> tr("В процессе изучения", "Learning now")
        CardStatus.REVIEW_WAITING -> if (details.reviewDueInMillis > 0) {
            val minutes = (details.reviewDueInMillis / 60_000L).coerceAtLeast(1)
            val days = (minutes / 1440).toInt()
            val time = "${minutes / 60 % 24}:${(minutes % 60).toString().padStart(2, '0')}"
            val dayUnit = pluralNoun(days, "день", "дня", "дней", "day", "days")
            val remaining = if (days > 0) "$days $dayUnit $time" else time
            tr("До повторения: $remaining", "Until review: $remaining")
        } else tr("В очереди на повторение; срок уже наступил", "Review is due")
        CardStatus.MASTERED -> tr("Выучена", "Learned")
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (safeForExercise) tr("Состояние карточки", "Card status") else tr("Карточка", "Card")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showCardContent) {
                    Text(displayHanzi(card.hanzi), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(card.pinyin, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { pronounce(card.hanzi) }) { Text("🔊") }
                    }
                    Text(card.translation, style = MaterialTheme.typography.bodyLarge)
                    if (card.partOfSpeech.isNotBlank()) Text(card.partOfSpeech, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (card.note.isNotBlank()) Text(card.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!safeForExercise) {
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
                }
                if (showCardContent) HorizontalDivider()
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
                if (safeForExercise) {
                    RecentCardExercises(recentExercises)
                } else {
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
                }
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
private fun RecentCardExercises(exercises: List<CardExerciseHistoryItem>?) {
    Text(tr("Последние 10 упражнений", "Last 10 exercises"),
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
    if (exercises == null) {
        Text(tr("Загрузка…", "Loading…"))
        return
    }
    if (exercises.isEmpty()) Text(tr("Ответов пока нет", "No answers yet"))
    exercises.forEachIndexed { index, exercise ->
        if (index > 0) HorizontalDivider()
        val title = ExerciseType.entries.firstOrNull { it.name == exercise.type }?.title
            ?: exercise.type.ifBlank { tr("Тип не записан", "Exercise type unavailable") }
        val result = if (exercise.correct) tr("Верно", "Correct") else tr("С ошибкой", "With errors")
        val score = exercise.cycleCorrect?.toString() ?: "—"
        val debt = exercise.debtCount?.toString() ?: "—"
        Text("${index + 1}. $title · $result", fontWeight = FontWeight.Medium)
        Text(tr("Баллы $score · Долги $debt", "Score $score · Debts $debt"), style = MaterialTheme.typography.bodySmall)
        exercise.progress?.let { progress ->
            val label = when (progress.unit) {
                ExerciseProgressUnit.WORDS -> tr("Слова", "Words")
                ExerciseProgressUnit.COMPONENTS -> tr("Компоненты", "Components")
                ExerciseProgressUnit.CHARACTERS -> tr("Иероглифы", "Characters")
                ExerciseProgressUnit.STROKES -> tr("Черты", "Strokes")
                ExerciseProgressUnit.PAIRS -> tr("Пары", "Pairs")
                ExerciseProgressUnit.STEPS -> tr("Шаги", "Steps")
                ExerciseProgressUnit.TONES -> tr("Этап тонов", "Tone stage")
            }
            Text("$label ${progress.reached}/${progress.total}", style = MaterialTheme.typography.bodySmall)
        }
        exercise.phrase?.let { Text(it) }
        exercise.dictionary?.let {
            Text(tr("Словарь фразы · $it", "Phrase dictionary · $it"), style = MaterialTheme.typography.bodySmall)
        }
    }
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
internal fun PhrasesPage(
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
internal fun PhraseInfoDialog(
    phrase: DictionaryPhrase,
    details: PhraseLearningDetails,
    wordPlanner: PhraseUnlockPlanner,
    correctAnswersRequired: Int = 3,
    speechWarmupEnabled: Boolean = true,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val voice = rememberChineseSpeech()
    val speech = voice.engine
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Фраза", "Phrase")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(phrase.content, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { voice.speak(phrase.content, speechWarmupEnabled) }, enabled = speech != null) { Text("🔊") }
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
