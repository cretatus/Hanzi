package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import ru.kuzmin.hanzi.data.HanziCard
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
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val byId = remember(cards) { cards.associateBy { it.id } }
    val selectionCards = remember(cards, pinyinMode) { matchingSelectionCards(cards, pinyinMode) }
    val candidates = remember(selectionCards, anchorId, requiredIds) {
        if (requiredIds == null) wordMatchingCandidates(selectionCards, anchorId, preserveInputOrder = true) else
            phraseMatchingCandidates(requiredIds.mapNotNull(byId::get), cards.filter { it.id !in requiredIds })
    }
    val minimum = if (requiredIds == null) WORD_MATCHING_PAIR_COUNT else 1
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp).testTag("matching.screen")) {
        val wordWidth = (maxWidth - 8.dp) * 0.38f
        val wordTextWidth = with(density) { (wordWidth - 8.dp - 22.dp).roundToPx().coerceAtLeast(1) }
        fun written(card: HanziCard) = card.hanzi.replace(Regex("(?<=\\p{IsHan})\\d+$"), "")
        fun wordFont(card: HanziCard, family: FontFamily, baseSize: Float): Float {
            val naturalWidth = measurer.measure(written(card), TextStyle(fontSize = baseSize.sp, fontFamily = family)).size.width.coerceAtLeast(1)
            return baseSize * minOf(1f, (wordTextWidth - 2).coerceAtLeast(1).toFloat() / naturalWidth)
        }
        val instruction = if (pinyinMode) tr("Сопоставьте иероглифы и пиньинь.", "Match characters and pinyin.") else if (requiredIds == null) tr("Сопоставьте слова и переводы.", "Match words and translations.") else
            tr("Слова фразы и отвлекающие: сопоставьте переводы.", "Match the phrase words and distractors to their translations.")
        val failureMessage = tr("Не удалось сохранить ответ. Повторите выбор.", "Could not save. Try again.")
        val fullWidth = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        val instructionHeight = with(density) { maxOf(48.dp, measurer.measure(instruction, TextStyle(fontSize = 18.sp), constraints = Constraints(maxWidth = fullWidth)).size.height.toDp()) }
        val visible = candidates.size
        if (requiredIds == null && board != null && board.wordOrder.size < WORD_MATCHING_PAIR_COUNT) {
            LaunchedEffect(board.wordOrder, cards) {
                val full = fillWordMatchingBoard(board, selectionCards)
                if (full == null) onUnavailable() else onReady(full)
            }
            return@BoxWithConstraints
        }
        if (board == null) {
            LaunchedEffect(visible, candidates) {
                if (visible < minimum) onUnavailable() else onReady(makeWordMatchingBoard(candidates.take(visible)))
            }
            return@BoxWithConstraints
        }
        val pool = board.wordOrder.mapNotNull(byId::get)
        val meanings = remember(board.wordOrder.toSet()) { pool.associate { it.id to translationSense(it.translation) } }
        fun rightText(card: HanziCard) = if (pinyinMode) card.pinyin else meanings[card.id].orEmpty()
        if (pool.size != board.wordOrder.size) {
            LaunchedEffect(board) { onUnavailable() }
            return@BoxWithConstraints
        }
        val handwritten = remember(board.wordOrder.toSet(), hanziFontMode) {
            handwrittenHanzi(hanziFontMode, board.wordOrder.all { it in previouslyCorrectIds }, Random.nextBoolean())
        }
        val hanziFamily = if (handwritten) HandwrittenHanziFont else FontFamily.Default
        var working by remember(board.wordOrder) { mutableStateOf(board) }
        var attempts by remember(board.wordOrder.toSet()) { mutableStateOf(emptyList<Pair<Long,Long>>()) }
        var left by remember(board.wordOrder) { mutableStateOf<Long?>(null) }
        var right by remember(board.wordOrder) { mutableStateOf<Long?>(null) }
        var wrong by remember(board.wordOrder) { mutableStateOf<Pair<Long, Long>?>(null) }
        var message by remember(board.wordOrder) { mutableStateOf("") }
        var feedbackRevision by remember { mutableIntStateOf(0) }
        var readingPair by remember(board.wordOrder) { mutableStateOf<Pair<Boolean, Long>?>(null) }
        var savingPair by remember(board.wordOrder) { mutableStateOf<Pair<Long, Long>?>(null) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(feedbackRevision) { if (wrong != null) { delay(650); wrong = null } }
        fun select(id: Long, word: Boolean) {
            if (savingPair != null || id in working.matched) return
            if (word) {
                left = if (left == id) null else id
            } else right = if (right == id) null else id
            val a = left ?: return
            val b = right ?: return
            if (!working.accepts(a, b)) return
            val before = working
            val after = before.answer(a, b)
            savingPair = a to b
            working = after
            if (a == b) { wrong = null; message = "✓" }
            else { wrong = a to b; message = "✗"; feedbackRevision++ }
            left = null
            right = null
            scope.launch {
                try {
                    if (onPair(a, b, after)) attempts=attempts+(a to b) else {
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
            val panels=headerPanels?.invoke(working,attempts.size) ?: ExercisePanels(EmptyStatusPanel,
                database?.let { rememberDailyProgressPanel(it,attempts.size,System.currentTimeMillis()) } ?: LoadingProgressPanel)
            ExerciseHeader(onBack,panels,backTag="matching.back") {
                if (working.complete && savingPair == null) ExerciseCommentButton(aiTemplates,
                    answerContext={ ru.kuzmin.hanzi.training.AiAnswerContext(answer=buildString {
                        appendLine(if(pinyinMode) "Задание: сопоставить иероглифы с пиньинем" else "Задание: сопоставить слова с переводами")
                        appendLine(aiExpressions(pool)); appendLine("Ответы пользователя:")
                        attempts.forEach { (a,b) -> appendLine("${byId[a]?.hanzi} → ${if(pinyinMode) byId[b]?.pinyin else meanings[b]}: ${if(a==b) "верно" else "ошибка"}") }
                        appendLine("Все пары в итоге найдены. Объясни именно отмеченные ошибки; при их отсутствии не выдумывай их.")
                    }) }) { aiExpressions(pool) }
                TextButton(onClick = onSoundToggle, modifier = Modifier.size(34.dp).testTag("matching.sound"),contentPadding=PaddingValues(0.dp)) { Text(if (soundEnabled) "🔊" else "🔇") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().testTag("matching.content")) {
            heading?.let { Text(it,style=MaterialTheme.typography.titleSmall) }
            Spacer(Modifier.height(8.dp))
            Text(instruction, style = TextStyle(fontSize = 18.sp), modifier = Modifier.height(instructionHeight))
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).fillMaxWidth().testTag("matching.rows")) {
            working.wordOrder.indices.forEach { index ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true to working.wordOrder[index], false to working.translationOrder[index]).forEach { (word, id) ->
                        key(word, id) {
                        val matched = id in working.matched
                        val selected = if (word) left == id else right == id
                        val background = when {
                            matched -> Color(0xFFD7EDDF)
                            (if (word) wrong?.first == id else wrong?.second == id) -> MaterialTheme.colorScheme.errorContainer
                            selected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Button(onClick = {
                            readingPair = word to id
                            if (soundEnabled && (word && !pinyinMode || !word && pinyinMode)) pronounce(byId.getValue(id).hanzi)
                            if (!matched) select(id, word)
                        },
                            enabled = savingPair == null,
                            modifier = Modifier.weight(if (word) 0.38f else 0.62f).fillMaxHeight().testTag("matching.${if (word) "word" else "translation"}.$id"),
                            shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = if (word) 4.dp else 8.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = background,
                                contentColor = MaterialTheme.colorScheme.onSurface, disabledContainerColor = background,
                                disabledContentColor = Color(0xFF487557)),
                        ) {
                            if (word) Box(Modifier.fillMaxSize()) {
                                Column(Modifier.fillMaxSize().padding(end = 22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Text(styledHanzi(written(byId.getValue(id)), hanziFamily), maxLines = 1, softWrap = false,
                                        modifier = Modifier.testTag("matching.hanzi.$id").semantics { handwrittenHanziStyle = handwritten },
                                        style = TextStyle(fontSize = wordFont(byId.getValue(id), hanziFamily, if (handwritten) 29f else 28f).sp,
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
                                Box(Modifier.align(Alignment.TopEnd).size(20.dp).testTag("matching.badge.$id").background(
                                    if (id in learnedIds) Color(0xFFA5D6A7) else MaterialTheme.colorScheme.primaryContainer, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    val count = ru.kuzmin.hanzi.training.pendingMatchingCount(id, correctCounts, learnedIds, correctAnswersRequired, savingPair).toString()
                                    Text(count, modifier = Modifier.testTag("matching.count.$id"), maxLines = 1,
                                        style = TextStyle(fontSize = if (count.length <= 2) 10.sp else 8.sp),
                                        color = if (id in learnedIds) Color(0xFF14532D) else MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            } else if(pinyinMode && matched) Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    MatchingScrollableText(rightText(byId.getValue(id)),readingPair==(word to id))
                                }
                                Box(Modifier.weight(1f).fillMaxWidth().testTag("matching.meaning.$id")) {
                                    MatchingScrollableText(byId.getValue(id).translation,readingPair==(word to id),fontSize=13f)
                                }
                            } else MatchingScrollableText(if (matched && !pinyinMode) byId.getValue(id).translation else rightText(byId.getValue(id)), selected || readingPair == (word to id))
                        }
                        }
                    }
                }
                if (index < board.wordOrder.lastIndex) Spacer(Modifier.height(6.dp))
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
            Button(onClick = onNext, enabled = working.complete && savingPair == null, modifier = Modifier.fillMaxWidth().height(56.dp).testTag("matching.next")) {
                Text(tr("Далее", "Next"))
            }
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
