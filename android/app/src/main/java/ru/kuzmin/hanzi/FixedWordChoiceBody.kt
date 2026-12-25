package ru.kuzmin.hanzi

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.delay
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.isSpokenPinyinPrompt
import ru.kuzmin.hanzi.training.wordChoiceDetails
import ru.kuzmin.hanzi.ui.*

/** Fixed prompt/feedback slots and equal answer rows anchored to the bottom. */
@Composable
internal fun FixedWordChoiceBody(question: TrainingQuestion, checked: String?, feedback: HanziCard,
    wordFont: FontFamily?, handwritten: Boolean, soundEnabled: Boolean,
    onAnswer: (String) -> Unit, pronounce: (String) -> Unit, modifier: Modifier = Modifier) {
    if (question.type == ExerciseType.HANZI_TO_TONE_GRID &&
        ToneGridAnswerField(question, checked, soundEnabled, onAnswer, pronounce, modifier)) return
    var readingPart by remember(question) { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var readingPrompt by remember(question) { mutableStateOf(false) }
    var readingFeedback by remember(question) { mutableStateOf<String?>(null) }
    val audio = question.type in setOf(ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION)
    val hanziPrompt = question.type in setOf(ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TONE_GRID)
    BoxWithConstraints(modifier) {
        val minimumChoices = (48 * question.options.size + 6 * (question.options.size - 1).coerceAtLeast(0)).dp
        val upperHeight = (maxHeight - minimumChoices - 6.dp).coerceAtLeast(0.dp).coerceAtMost(224.dp)
        val feedbackHeight = (upperHeight * 0.58f).coerceAtMost(130.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().height(upperHeight).testTag("training.choice.upper")) {
                Text(question.type.prompt, style = TextStyle(fontSize = 18.sp), maxLines = 2,
                    modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (audio) OutlinedButton(onClick = { pronounce(question.card.hanzi) }, enabled = soundEnabled,
                        modifier = Modifier.fillMaxWidth().testTag("training.prompt.replay")) { Text(tr("🔊 Прослушать", "🔊 Listen")) }
                    else {
                        val promptSize = if (hanziPrompt) 64f else 34f
                        ChoiceScrollableText(question.question, readingPrompt, TextStyle(fontSize = promptSize.sp,
                            lineHeight = (promptSize * 1.2f).sp, textAlign = TextAlign.Center), wordFont,
                            Modifier.weight(1f).fillMaxHeight().testTag("training.question").semantics { handwrittenHanziStyle = handwritten },
                            onClick = { readingPrompt = !readingPrompt }, minimumFontSize = 22f)
                        if (question.type.isSpokenPinyinPrompt() && soundEnabled) IconButton(
                            onClick = { pronounce(question.card.hanzi) }, modifier = Modifier.size(48.dp).testTag("training.prompt.replay")) { Text("🔊") }
                    }
                }
                Box(Modifier.fillMaxWidth().height(feedbackHeight)) {
                    if (checked != null) Card(Modifier.fillMaxSize().testTag("training.choice.feedback"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        // Only the feedback panel may scroll on small screens; answer rows never move.
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(6.dp)) {
                            Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
                                HanziFontComparison(feedback.hanzi, Modifier.weight(1f), compact = true, preferredSize = 28f)
                                val description = tr("Озвучить слово", "Play word")
                                IconButton(onClick = { pronounce(feedback.hanzi) }, enabled = soundEnabled,
                                    modifier = Modifier.size(48.dp).testTag("training.word.replay").semantics { contentDescription = description }) { Text("🔊") }
                            }
                            ChoiceScrollableText(feedback.pinyin, readingFeedback == "pinyin", TextStyle(fontSize = 18.sp, lineHeight = 22.sp), null,
                                Modifier.fillMaxWidth().height(24.dp).testTag("training.feedback.pinyin"), onClick = { readingFeedback = if (readingFeedback == "pinyin") null else "pinyin" })
                            ChoiceScrollableText(feedback.translation, readingFeedback == "translation", TextStyle(fontSize = 18.sp, lineHeight = 22.sp), null,
                                Modifier.fillMaxWidth().height(42.dp).testTag("training.feedback.translation"), onClick = { readingFeedback = if (readingFeedback == "translation") null else "translation" })
                            if (feedback.note.isNotBlank()) Text(feedback.note, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth().weight(1f).testTag("training.choice.options"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                question.options.forEachIndexed { index, answer ->
                    val background = when {
                        checked == null -> MaterialTheme.colorScheme.surfaceVariant
                        answer == question.correctAnswer -> Color(0xFFB9E7C3)
                        answer == checked -> Color(0xFFFFC1C1)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    fun choose(primary: Boolean) {
                        readingPart = index to primary
                        if (checked == null) onAnswer(answer)
                    }
                    ElevatedButton(onClick = { choose(true) },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                            .testTag(if (answer == question.correctAnswer) "training.answer.correct" else "training.answer.$index"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.elevatedButtonColors(containerColor = background)) {
                        val hasHanzi = answer.any { it in '\u3400'..'\u9fff' }
                        val size = if (hasHanzi) 36f else 20f
                        ChoiceScrollableText(answer, readingPart == (index to true), TextStyle(fontSize = size.sp,
                            lineHeight = (size * 1.2f).sp, fontWeight = FontWeight.Medium), wordFont,
                            Modifier.weight(1f).fillMaxHeight().testTag("training.option.primary.$index"), onClick = { choose(true) },
                            minimumFontSize = if (hasHanzi) 18f else 16f)
                        if (checked != null) {
                            Spacer(Modifier.width(10.dp))
                            val details = question.optionCards[answer]?.let { wordChoiceDetails(question.type, it) }.orEmpty()
                            ChoiceScrollableText(details, readingPart == (index to false), TextStyle(fontSize = 15.sp, lineHeight = 19.sp), null,
                                Modifier.weight(1f).fillMaxHeight().testTag("training.option.details.$index"), onClick = { choose(false) }, minimumFontSize = 13f)
                        }
                    }
                }
            }
        }
    }
}

/** Both halves have independent scroll states; tapping a hint cannot move the primary text. */
@Composable
internal fun ChoiceScrollableText(text: String, reading: Boolean, style: TextStyle, family: FontFamily?,
    modifier: Modifier, onClick: () -> Unit, minimumFontSize: Float = 14f) {
    val scroll = rememberScrollState()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val displayed = remember(text, family) { styledHanzi(text.replace(Regex("(?<=\\p{IsHan})\\d+$"), ""), family) }
    LaunchedEffect(text) { scroll.scrollTo(0) }
    LaunchedEffect(reading, text, scroll.maxValue) {
        if (reading) {
            scroll.scrollTo(0)
            delay(650)
            while (scroll.maxValue > 0) {
                scroll.animateScrollTo(scroll.maxValue, tween(maxOf(1600, text.length * 45)))
                delay(1200)
                scroll.animateScrollTo(0, tween(600))
                delay(900)
            }
        }
    }
    BoxWithConstraints(modifier.clipToBounds().clickable(onClick = onClick)) {
        val fittedStyle = remember(displayed, style, minimumFontSize, maxWidth, maxHeight, density) {
            val constraints = Constraints(maxWidth = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1),
                maxHeight = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1))
            val base = style.fontSize.value
            val ratio = (style.lineHeight.value / base).takeIf { it.isFinite() } ?: 1.2f
            fun scaled(size: Float) = style.copy(fontSize = size.sp, lineHeight = (size * ratio).sp)
            fun fits(size: Float) = !measurer.measure(displayed, scaled(size), constraints = constraints).hasVisualOverflow
            if (fits(base)) style else {
                var lower = minimumFontSize.coerceAtMost(base)
                var upper = base
                // Extremely long entries retain local scrolling at a readable minimum.
                if (fits(lower)) repeat(8) {
                    val middle = (lower + upper) / 2
                    if (fits(middle)) lower = middle else upper = middle
                }
                scaled(lower)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = false).heightIn(min = maxHeight),
            verticalArrangement = Arrangement.Center) {
            Text(displayed, modifier = Modifier.fillMaxWidth(), style = fittedStyle)
        }
    }
}
