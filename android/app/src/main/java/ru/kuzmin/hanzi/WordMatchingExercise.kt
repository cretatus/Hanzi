package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.addMatchingDistractors
import ru.kuzmin.hanzi.data.recentMatchingTypesByCard
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr
import ru.kuzmin.hanzi.ui.HandwrittenHanziFont
import ru.kuzmin.hanzi.ui.handwrittenHanziStyle
import ru.kuzmin.hanzi.ui.styledHanzi
import kotlin.random.Random

@Composable
internal fun WordMatchingExercise(
    cards: List<HanziCard>, anchorId: Long?, board: WordMatchingBoard?, soundEnabled: Boolean,
    onSoundToggle: () -> Unit, pronounce: (String) -> Unit, onBack: () -> Unit,
    onReady: (WordMatchingBoard) -> Unit,
    onPair: suspend (Long, Long, WordMatchingBoard) -> Boolean,
    onNext: () -> Unit, onUnavailable: () -> Unit,
    requiredIds: List<Long>? = null,
    correctCounts: Map<Long, Int> = emptyMap(),
    learnedIds: Set<Long> = emptySet(),
    pinyinMode: Boolean = false,
    hanziFontMode: HanziFontMode = HanziFontMode.MIXED,
    previouslyCorrectIds: Set<Long> = cards.filter { it.correctAnswers > 0 }.mapTo(mutableSetOf()) { it.id },
    aiTemplates: ru.kuzmin.hanzi.training.AiPromptTemplates = ru.kuzmin.hanzi.training.AiPromptTemplates(),
    aiExpressions: (List<HanziCard>) -> String = { ru.kuzmin.hanzi.training.aiWordExpressions(it) },
    correctAnswersRequired: Int = 5,
    database: ru.kuzmin.hanzi.data.HanziDatabase? = null,
    headerPanels: (@Composable (WordMatchingBoard,Int) -> ExercisePanels)? = null,
    heading: String? = null,
    reviewStartingCorrectAnswers: Int = minOf(3, (correctAnswersRequired - 1).coerceAtLeast(0)),
    scheduledStates: Map<Long, ScheduledCard> = emptyMap(),
    onCardInfo: (HanziCard) -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val savedDecoys = remember(board?.displayIds?.toSet(),cards) {
        val missing=board?.displayIds.orEmpty().filterNot { id -> cards.any { it.id==id } }
        if(missing.isEmpty()) emptyList() else database?.getCardsByIds(missing,database.getApplicationLanguage().code).orEmpty()
    }
    val byId = remember(cards,savedDecoys) { (cards+savedDecoys).associateBy { it.id } }
    val distractorPairs = remember(database) { if(database==null) 0 else database.getTrainingSettings()?.matchingDistractorPairs ?: 2 }
    val targetCount = matchingTargetPairCount(distractorPairs)
    val eligibleCards = remember(cards, board, correctAnswersRequired, pinyinMode, database) {
        if (board?.leftLayout?.isNotEmpty() == true || database == null) cards else {
            val now = database.consolidationNow()
            val schedules = database.getScheduledCardsByIds(cards.map { it.id })
            val counts = matchingCycleCorrectCounts(schedules, correctAnswersRequired, now, reviewStartingCorrectAnswers)
            val candidates = cards.filter { it.id in board?.wordOrder.orEmpty() || (counts[it.id] ?: 0) < 5 }
            val type = if (pinyinMode) ExerciseType.WORD_PINYIN_MATCH else ExerciseType.WORD_MATCH
            val recent = database.recentMatchingTypesByCard(candidates.map { it.id })
            candidates.filter { it.id in board?.wordOrder.orEmpty() || type !in recent[it.id].orEmpty() }
        }
    }
    val selectionCards = remember(eligibleCards, pinyinMode) { matchingSelectionCards(eligibleCards, pinyinMode) }
    val candidates = remember(selectionCards, eligibleCards, anchorId, requiredIds,targetCount) {
        if (requiredIds == null) wordMatchingCandidates(selectionCards, anchorId, limit=targetCount,preserveInputOrder = true) else
            phraseMatchingCandidates(eligibleCards.filter { it.id in requiredIds }, eligibleCards.filter { it.id !in requiredIds },targetCount)
    }
    val minimum = if (requiredIds == null) targetCount else 1
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp).testTag("matching.screen")) {
        val screenHeight = maxHeight
        val wordWidth = (maxWidth - 8.dp) * 0.38f
        fun written(card: HanziCard) = card.hanzi.replace(Regex("(?<=\\p{IsHan})\\d+$"), "")
        fun wordFont(card: HanziCard, family: FontFamily, baseSize: Float, badgeSpace: Dp): Float {
            val wordTextWidth = with(density) { (wordWidth - 8.dp - badgeSpace).roundToPx().coerceAtLeast(1) }
            val naturalWidth = measurer.measure(written(card), TextStyle(fontSize = baseSize.sp, fontFamily = family)).size.width.coerceAtLeast(1)
            return baseSize * minOf(1f, (wordTextWidth - 2).coerceAtLeast(1).toFloat() / naturalWidth)
        }
        val instruction = if (pinyinMode) tr("Сопоставьте иероглифы и пиньинь.", "Match characters and pinyin.") else if (requiredIds == null) tr("Сопоставьте слова и переводы.", "Match words and translations.") else
            tr("Слова фразы и отвлекающие: сопоставьте переводы.", "Match the phrase words and distractors to their translations.")
        val failureMessage = tr("Не удалось сохранить ответ. Повторите выбор.", "Could not save. Try again.")
        val fullWidth = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        val instructionHeight = with(density) { maxOf(48.dp, measurer.measure(instruction, TextStyle(fontSize = 18.sp), constraints = Constraints(maxWidth = fullWidth)).size.height.toDp()) }
        val visible = candidates.size
        if (requiredIds == null && board != null && board.leftLayout.isEmpty() && board.wordOrder.size < targetCount) {
            LaunchedEffect(board.wordOrder, cards) {
                val full = fillWordMatchingBoard(board, selectionCards,pairCount=targetCount)
                if (full == null) onUnavailable() else onReady(full)
            }
            return@BoxWithConstraints
        }
        if (board == null) {
            LaunchedEffect(visible, candidates) {
                if (visible < minimum) onUnavailable() else {
                    val base=makeWordMatchingBoard(candidates.take(visible))
                    val ready = withContext(Dispatchers.IO) { database?.addMatchingDistractors(base,eligibleCards,pinyinMode,
                        distractorPairs, allowReviewFillers = requiredIds == null) ?: base }
                    if(database != null && (ready.leftOrder.size != WORD_MATCHING_PAIR_COUNT || ready.distractorCount != distractorPairs)) onUnavailable()
                    else onReady(ready)
                }
            }
            return@BoxWithConstraints
        }
        val pool = board.displayIds.mapNotNull(byId::get)
        val meanings = remember(board.displayIds.toSet()) { pool.associate { it.id to translationSense(it.translation) } }
        fun rightText(card: HanziCard) = if (pinyinMode) card.pinyin else meanings[card.id].orEmpty()
        if (pool.size != board.displayIds.size) {
            LaunchedEffect(board) { onUnavailable() }
            return@BoxWithConstraints
        }
        val handwritten = remember(board.wordOrder.toSet(), hanziFontMode) {
            handwrittenHanzi(hanziFontMode, board.wordOrder.all { it in previouslyCorrectIds }, Random.nextBoolean())
        }
        val hanziFamily = if (handwritten) HandwrittenHanziFont else FontFamily.Default
        var working by remember(board.wordOrder) { mutableStateOf(board) }
        val attempts = working.balanceEvents.map { it.left to it.right }
        var left by remember(board.wordOrder) { mutableStateOf<Long?>(null) }
        var right by remember(board.wordOrder) { mutableStateOf<Long?>(null) }
        var wrong by remember(board.wordOrder) { mutableStateOf<Pair<Long, Long>?>(null) }
        var message by remember(board.wordOrder) { mutableStateOf("") }
        var feedbackRevision by remember { mutableIntStateOf(0) }
        var readingPair by remember(board.wordOrder) { mutableStateOf<Pair<Boolean, Long>?>(null) }
        var savingPair by remember(board.wordOrder) { mutableStateOf<Pair<Long, Long>?>(null) }
        var savingCounts by remember(board.wordOrder) { mutableStateOf<Map<Long,Int>>(emptyMap()) }
        var savingLearned by remember(board.wordOrder) { mutableStateOf<Set<Long>>(emptySet()) }
        var savingStates by remember(board.wordOrder) { mutableStateOf<Map<Long,ScheduledCard>>(emptyMap()) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(feedbackRevision) { if (wrong != null) { delay(650); wrong = null } }
        fun select(id: Long, word: Boolean) {
            if (savingPair != null || working.complete || id in working.matched) return
            if (word) {
                left = if (left == id) null else id
            } else right = if (right == id) null else id
            val a = left ?: return
            val b = right ?: return
            if (!working.accepts(a, b)) return
            val before = working
            // Counts normally arrive with the board. During initial asynchronous
            // loading, read the selected cards before calculating their losses.
            val extraStates = if (database != null && (a !in correctCounts || b !in correctCounts ||
                    a !in scheduledStates || b !in scheduledStates))
                database.getScheduledCardsByIds(listOf(a,b)) else emptyList()
            val counts = matchingCycleCorrectCounts(extraStates,correctAnswersRequired,
                database?.consolidationNow() ?: System.currentTimeMillis(),reviewStartingCorrectAnswers) + correctCounts
            val learned = learnedIds + learnedMatchingWordIds(extraStates,database?.consolidationNow() ?: System.currentTimeMillis())
            val after = before.answerWithBalance(a, b, counts,learned,reviewStartingCorrectAnswers)
            savingCounts = counts
            savingLearned = learned
            savingStates = scheduledStates + extraStates.associateBy { it.cardId }
            savingPair = a to b
            working = after
            if (a == b) { wrong = null; message = "✓" }
            else { wrong = a to b; message = "✗"; feedbackRevision++ }
            left = null
            right = null
            scope.launch {
                try {
                    if (!onPair(a, b, after)) {
                        working = before
                        wrong = null
                        message = "!"
                    }
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (_: Exception) {
                    working = before
                    wrong = null
                    message = "!"
                } finally { savingPair = null }
            }
        }
        Column(Modifier.fillMaxSize()) {
            val panelRevision=attempts.size * 2 + if (savingPair == null) 1 else 0
            val originalPanels=headerPanels?.invoke(working,panelRevision) ?: ExercisePanels(EmptyStatusPanel,
                database?.let { rememberDailyProgressPanel(it,panelRevision,System.currentTimeMillis()) } ?: LoadingProgressPanel)
            fun signed(value: Int) = if (value >= 0) "+$value" else value.toString()
            val balanceDetails = buildString {
                appendLine(tr("Баланс за текущее сопоставление: ${signed(working.balance)}",
                    "Balance for this matching exercise: ${signed(working.balance)}"))
                appendLine(tr("Правильные пары: ${working.balanceEvents.count { it.correct }}",
                    "Correct pairs: ${working.balanceEvents.count { it.correct }}"))
                appendLine(tr("Ошибочные пары: ${working.balanceEvents.count { !it.correct }}",
                    "Incorrect pairs: ${working.balanceEvents.count { !it.correct }}"))
                appendLine(tr("За правильную пару: +1. При ошибке вычитаются очки двух выбранных карточек до обнуления.",
                    "A correct pair adds 1. An error subtracts both selected cards' points before reset, including distractors."))
                if (working.balanceHistoryIncomplete) appendLine(tr(
                    "Счётчик начат после обновления: предыдущие ответы этого упражнения не учтены.",
                    "The counter started after the update; earlier answers in this exercise are not included."))
                if (originalPanels.status.enabled && originalPanels.status.details.isNotBlank()) {
                    appendLine()
                    appendLine(originalPanels.status.details)
                }
                if (working.balanceEvents.isNotEmpty()) {
                    appendLine()
                    appendLine(tr("Выбранные пары:", "Selected pairs:"))
                    working.balanceEvents.forEach { event ->
                        val word = byId[event.left]?.let(::written).orEmpty()
                        val chosen = byId[event.right]?.let(::rightText).orEmpty()
                        if (event.correct) appendLine("✓ $word — $chosen: +1")
                        else appendLine("✕ $word — $chosen: ${signed(event.change)} " +
                            tr("(слово ${signed(-event.leftLost)}, выбранный вариант ${signed(-event.rightLost)})",
                                "(word ${signed(-event.leftLost)}, selected answer ${signed(-event.rightLost)})"))
                    }
                }
            }
            val panels=ExercisePanels(ProgressPanel(signed(working.balance), tr("Баланс сопоставления", "Matching balance"),
                balanceDetails),originalPanels.series)
            ExerciseHeader(onBack,panels,backTag="matching.back") {
                if (working.complete && savingPair == null) ExerciseCommentButton(aiTemplates,
                    answerContext={ matchingAiAnswerContext(working,pool,pinyinMode) }) { aiExpressions(pool) }
                TextButton(onClick = onSoundToggle, modifier = Modifier.size(34.dp).testTag("matching.sound"),contentPadding=PaddingValues(0.dp)) { Text(if (soundEnabled) "🔊" else "🔇") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().testTag("matching.content")) {
            heading?.let { Text(it,style=MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.height(8.dp))
            Text(if(working.distractorCount>0) tr("Соберите "+working.wordOrder.size+" пар. Лишние карточки не сопоставляйте.", "Match "+working.wordOrder.size+" pairs. Leave the extra cards unmatched.")
                else instruction, style = TextStyle(fontSize = 18.sp), modifier = Modifier.heightIn(min=instructionHeight))
            Spacer(Modifier.height(8.dp))
            val scrollRows=working.leftOrder.size>WORD_MATCHING_PAIR_COUNT
            val rowHeight=((screenHeight-196.dp)/working.leftOrder.size - 3.dp).coerceIn(44.dp,68.dp)
            Column(Modifier.weight(1f).fillMaxWidth().then(if(scrollRows) Modifier.verticalScroll(rememberScrollState()) else Modifier).testTag("matching.rows")) {
            working.leftOrder.indices.forEach { index ->
                Row(Modifier.fillMaxWidth().then(if(scrollRows) Modifier.height(rowHeight) else Modifier.weight(1f)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true to working.leftOrder[index], false to working.rightOrder[index]).forEach { (word, id) ->
                        key(word, id) {
                        val displayId = if (word) id else matchingDisplayedRightId(working,index)
                        val displayCard = byId.getValue(displayId)
                        val matched = id in working.matched
                        val selected = if (word) left == id else right == id
                        val background = when {
                            matched -> Color(0xFFD7EDDF)
                            (if (word) wrong?.first == id else wrong?.second == id) -> MaterialTheme.colorScheme.errorContainer
                            selected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Button(onClick = {
                            if (working.complete && savingPair == null) {
                                onCardInfo(displayCard)
                            } else {
                                readingPair = word to id
                                if (soundEnabled && (word && !pinyinMode || !word && pinyinMode)) pronounce(byId.getValue(id).hanzi)
                                if (!matched) select(id, word)
                            }
                        },
                            enabled = savingPair == null,
                            modifier = Modifier.weight(if (word) 0.38f else 0.62f).fillMaxHeight().testTag("matching.${if (word) "word" else "translation"}.$id"),
                            shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = if (word) 4.dp else 8.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = background,
                                contentColor = MaterialTheme.colorScheme.onSurface, disabledContainerColor = background,
                                disabledContentColor = Color(0xFF487557)),
                        ) {
                            if (word) Box(Modifier.fillMaxSize()) {
                                val badgeVisible = working.distractorCount == 0 || matched || working.complete
                                val label = pendingMatchingLabel(id,
                                    if(savingPair != null) savingCounts else correctCounts,
                                    if(savingPair != null) savingLearned else learnedIds,
                                    correctAnswersRequired,savingPair,reviewStartingCorrectAnswers,
                                    (if(savingPair != null) savingStates else scheduledStates)[id],
                                    if(pinyinMode) ru.kuzmin.hanzi.data.ExerciseType.WORD_PINYIN_MATCH else ru.kuzmin.hanzi.data.ExerciseType.WORD_MATCH)
                                val badgeStyle = TextStyle(fontSize = if (label.length <= 2) 10.sp else 9.sp)
                                val badgeWidth = with(density) { maxOf(20.dp,measurer.measure(label,badgeStyle).size.width.toDp()+8.dp) }
                                val badgeSpace = if(badgeVisible) badgeWidth+2.dp else 22.dp
                                Column(Modifier.fillMaxSize().padding(end = badgeSpace),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Text(styledHanzi(written(byId.getValue(id)), hanziFamily), maxLines = 1, softWrap = false,
                                        modifier = Modifier.testTag("matching.hanzi.$id").semantics { handwrittenHanziStyle = handwritten },
                                        style = TextStyle(fontSize = wordFont(byId.getValue(id), hanziFamily, if (handwritten) 29f else 28f, badgeSpace).sp,
                                            lineHeight = 30.sp, letterSpacing = 0.sp,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false)))
                                    if (matched && !pinyinMode) BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val pinyin = byId.getValue(id).pinyin
                                        val available = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
                                        val fittedStyle = remember(pinyin, available, density) {
                                            fun style(size: Float) = TextStyle(fontSize = size.sp, lineHeight = 12.sp,
                                                letterSpacing = 0.sp, fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
                                                textAlign = TextAlign.Center,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false))
                                            var lower = 1f
                                            var upper = 10f
                                            repeat(8) {
                                                val middle = (lower + upper) / 2
                                                if (measurer.measure(pinyin, style(middle)).size.width <= (available - 2).coerceAtLeast(1)) lower = middle
                                                else upper = middle
                                            }
                                            style(lower)
                                        }
                                        Text(pinyin, maxLines = 1, softWrap = false,
                                            modifier = Modifier.fillMaxWidth().testTag("matching.pinyin.$id"),
                                            style = fittedStyle)
                                    }
                                }
                                if(badgeVisible) Box(Modifier.align(Alignment.TopEnd).width(badgeWidth).height(20.dp).testTag("matching.badge.$id").background(
                                    if (id in learnedIds) Color(0xFFA5D6A7) else MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Text(label, modifier = Modifier.testTag("matching.count.$id"), maxLines = 1,
                                        style = badgeStyle,
                                        color = if (id in learnedIds) Color(0xFF14532D) else MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            } else if(pinyinMode && (matched || working.complete)) Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    MatchingScrollableText(rightText(displayCard),readingPair==(word to id))
                                }
                                Box(Modifier.weight(1f).fillMaxWidth().testTag("matching.meaning.$id")) {
                                    MatchingScrollableText(displayCard.translation,readingPair==(word to id),fontSize=13f)
                                }
                            } else MatchingScrollableText(if ((matched || working.complete) && !pinyinMode) displayCard.translation else rightText(displayCard), selected || readingPair == (word to id))
                        }
                        }
                    }
                }
                if (index < working.leftOrder.lastIndex) Spacer(Modifier.height(if(scrollRows) 3.dp else 6.dp))
            }
            }
            Spacer(Modifier.height(8.dp))
            if (message == "!") Text(failureMessage, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("matching.feedback"), style = TextStyle(fontSize = 14.sp))
            Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (savingPair != null) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("matching.saving"))
            }
            if(working.distractorCount==0 || working.complete) Button(onClick = onNext, enabled = working.complete && savingPair == null, modifier = Modifier.fillMaxWidth().height(56.dp).testTag("matching.next")) {
                Text(tr("Далее", "Next"))
            } else Spacer(Modifier.height(56.dp))
        }
    }
}

@Composable
private fun MatchingScrollableText(text: String, reading: Boolean, fontSize: Float = 16f) {
    val scroll = rememberScrollState()
    LaunchedEffect(reading, text) {
        scroll.scrollTo(0)
        if (reading) {
            delay(700)
            while (scroll.maxValue > 0) {
                scroll.animateScrollTo(scroll.maxValue, tween(maxOf(1600, text.length * 45)))
                delay(1200)
                scroll.animateScrollTo(0, tween(600))
                delay(900)
            }
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().verticalScroll(scroll, enabled = false)) {
        Text(text, modifier = Modifier.fillMaxWidth(), style = TextStyle(fontSize = fontSize.sp, lineHeight = (fontSize+4).sp))
    }
}
