package ru.kuzmin.hanzi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

internal enum class PhraseWordStatus { NEW, LEARNED, LEARNING, DEBT }

internal data class PhraseWordInfo(val pinyin: String, val status: PhraseWordStatus, val cardId: Long? = null)

internal data class PhraseWordDisplay(val words: List<String> = emptyList(), val info: Map<String, PhraseWordInfo> = emptyMap())

/** Immediate status of a word already placed into a chain, from its current card schedule state. */
internal fun chainBuiltWordStatus(state: ScheduledCard?, now: Long, fallback: PhraseWordStatus = PhraseWordStatus.LEARNING): PhraseWordStatus = when {
    state == null -> fallback
    state.exerciseDebts.isNotEmpty() -> PhraseWordStatus.DEBT
    state.status == CardStatus.MASTERED || state.status == CardStatus.REVIEW_WAITING && state.nextReviewAt > now -> PhraseWordStatus.LEARNED
    state.status == CardStatus.NEW -> PhraseWordStatus.NEW
    else -> PhraseWordStatus.LEARNING
}

@Composable
internal fun rememberPhraseWords(
    db: HanziDatabase, question: TrainingQuestion, revision: Any?, vocabulary: PhraseVocabulary,
    config: SchedulerConfig, now: Long, preview: HeaderAnswer? = null,
): PhraseWordDisplay {
    val phrase = question.phrase ?: return PhraseWordDisplay()
    val display by key(question) {
        produceState(PhraseWordDisplay(), revision, preview) {
            value = withContext(Dispatchers.IO) {
                val linked = db.getCardsByIds(phrase.linkedCardIds + question.card.id)
                val actualWords = when (question.type) {
                    ExerciseType.SENTENCE_ORDER, ExerciseType.KEYBOARD_PHRASE -> question.sentenceOrderTask?.words
                    ExerciseType.SENTENCE_STEPS, ExerciseType.SENTENCE_WRITING ->
                        question.sequentialSteps.map { cardHanziKey(it.target.hanzi) }
                    else -> null
                }
                val words = actualWords ?: phraseAssemblyWords(phrase, vocabulary)
                    ?: PhraseVocabulary(linked.map { it.hanzi } + phrase.content.filter { it in '\u3400'..'\u9fff' }.map(Char::toString))
                        .words(phrase.content).orEmpty()
                val linkedWords = linked.mapTo(hashSetOf(), ::phraseMatchingWordKey)
                val optionWords = if (question.type == ExerciseType.SENTENCE_ORDER)
                    question.orderingTokens.map { it.substringAfter('|') } else emptyList()
                val uncovered = (words + optionWords).toSet() - linkedWords
                val known = if (uncovered.isEmpty()) emptyList() else
                    db.getKnownPhraseCards(1, emptySet()).filter { phraseMatchingWordKey(it) in uncovered }
                val cards = (linked + known).distinctBy { it.id }
                val saved = db.getScheduledCardsByIds(cards.map { it.id }).associateBy { it.cardId }
                val projected = db.headerAnswerStates(preview, config, now).second
                val introducing = vocabulary.newWordLimit > 0 && preview != null
                val answeredNewIds = if (introducing) db.newPhraseGapCardIds(question).toSet() else emptySet()
                val testedWords = if (question.type == ExerciseType.SENTENCE_ORDER || question.type == ExerciseType.KEYBOARD_PHRASE)
                    question.sentenceOrderTask?.missingWords else null
                val type = question.type
                val sequentialCards = question.sequentialSteps.associateBy { phraseMatchingWordKey(it.target) }
                val info = cards.groupBy(::phraseMatchingWordKey).mapValues { (word, choices) ->
                    val card = sequentialCards[word]?.target ?: choices.firstOrNull { it.id == question.card.id }
                        ?: choices.firstOrNull { saved[it.id]?.isLearnedAt(now) == true } ?: choices.first()
                    val stored = saved[card.id]
                    val proposed = projected[card.id] ?: stored
                    val state = if (introducing && stored?.status == CardStatus.NEW) {
                        if (card.id !in answeredNewIds) stored
                        else if (proposed?.status == CardStatus.NEW) CardScheduler(config).beginCycle(stored)
                        else proposed
                    } else proposed
                    val matchingDebt = state != null && type in state.exerciseDebts &&
                        (testedWords == null || word in testedWords) &&
                        db.debtPhraseContentKey(card, type) == phraseContentKey(phrase.content) &&
                        db.debtCanClose(card.id, type, now)
                    val status = when {
                        preview?.hintedWords?.contains(word) == true -> PhraseWordStatus.DEBT
                        matchingDebt -> PhraseWordStatus.DEBT
                        state?.isLearnedAt(now) == true -> PhraseWordStatus.LEARNED
                        state == null || state.status == CardStatus.NEW -> PhraseWordStatus.NEW
                        else -> PhraseWordStatus.LEARNING
                    }
                    PhraseWordInfo(card.pinyin, status, card.id)
                }
                PhraseWordDisplay(words, info)
            }
        }
    }
    return display
}

private fun ScheduledCard.isLearnedAt(now: Long) =
    status == CardStatus.MASTERED || (status == CardStatus.REVIEW_WAITING && nextReviewAt > now)

@Composable
internal fun PhraseWordChip(
    word: String, info: PhraseWordInfo?, pronounce: (String) -> Unit, modifier: Modifier = Modifier,
    onPlace: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, correctPosition: Boolean? = null,
    bold: Boolean = false, onInfo: (() -> Unit)? = null,
) {
    var hint by remember(word) { mutableIntStateOf(0) }
    val pinyin = info?.pinyin.orEmpty()
    LaunchedEffect(hint) {
        if (hint > 0) { delay(1800); hint = 0 }
    }
    val background = when (info?.status ?: PhraseWordStatus.NEW) {
        PhraseWordStatus.NEW -> Color(0xFFE2E2E5)
        PhraseWordStatus.LEARNED -> Color(0xFFD7EDDF)
        PhraseWordStatus.LEARNING -> Color.White
        PhraseWordStatus.DEBT -> Color(0xFFFFEDAA)
    }
    Box(contentAlignment = Alignment.TopCenter) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
            FilterChip(selected = false, onClick = {
                if (onInfo != null) onInfo()
                else if (onRemove != null) onRemove()
                else {
                    pronounce(word)
                    if (pinyin.isNotBlank()) hint++
                    onPlace?.invoke()
                }
            }, label = {
                Text(word, fontSize = 20.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    color = when (correctPosition) {
                        true -> Color(0xFF176D37)
                        false -> Color(0xFF9C2828)
                        null -> Color(0xFF202124)
                    })
            }, modifier = modifier,
                colors = FilterChipDefaults.filterChipColors(containerColor = background, labelColor = Color(0xFF202124)),
                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = false,
                    borderColor = Color(0xFF797B80),
                    borderWidth = if (onPlace != null || onRemove != null) 1.dp else 2.dp))
        }
        if (hint > 0) {
            Surface(modifier = Modifier.offset(y = (-28).dp), shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 2.dp) {
                Text(pinyin, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhraseWordRow(
    source: String, words: List<String>, modifier: Modifier = Modifier,
    content: @Composable (Int, String) -> Unit,
) {
    val separators = remember(source, words) { sentenceOrderSeparators(source, words) }
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (separators.first().isNotBlank()) Text(separators.first(), fontSize = 21.sp)
        words.forEachIndexed { index, word ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                content(index, word)
                if (separators[index + 1].isNotBlank()) Text(separators[index + 1], fontSize = 21.sp)
            }
        }
    }
}

@Composable
internal fun SpokenPhrase(source: String, display: PhraseWordDisplay, pronounce: (String) -> Unit,
    modifier: Modifier = Modifier, onCardInfo: ((Long) -> Unit)? = null) {
    if (display.words.isEmpty()) Text(source, modifier, fontSize = 21.sp)
    else PhraseWordRow(source, display.words, modifier) { _, word ->
        val cardId = display.info[word]?.cardId
        PhraseWordChip(word, display.info[word], pronounce,
            onInfo = if (onCardInfo != null && cardId != null) ({ onCardInfo(cardId) }) else null)
    }
}
