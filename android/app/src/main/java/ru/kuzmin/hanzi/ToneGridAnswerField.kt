package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import android.content.Context
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.toneGridSyllables
import ru.kuzmin.hanzi.ui.tr

internal object ToneVoices {
    @Volatile private var cached: Map<String,String>? = null
    fun load(context: Context): Map<String,String> = cached ?: synchronized(this) {
        cached ?: runCatching {
            val root = JSONObject(context.assets.open("tone_pronunciations.json").bufferedReader().use { it.readText() })
            root.keys().asSequence().associateWith { root.getString(it) }
        }.getOrElse {
            buildMap {
                runCatching { ComponentData.load(context) }.getOrDefault(emptyMap()).values.sortedBy { it.pinyin.size }.forEach { entry ->
                    entry.pinyin.filter(String::isNotBlank).forEach { putIfAbsent(it.lowercase(), entry.hanzi) }
                }
            }
        }.also { cached=it }
    }
}

private fun cardSyllables(card: HanziCard, voices: Map<String,String>) = toneGridSyllables(card.pinyin,
    card.hanzi.codePoints().toArray().count { Character.UnicodeScript.of(it)==Character.UnicodeScript.HAN },voices.keys)

internal fun cardToneSyllables(card: HanziCard, context: Context) = cardSyllables(card,ToneVoices.load(context))

internal fun canBuildToneGrid(card: HanziCard, context: Context): Boolean =
    !cardToneSyllables(card,context).isNullOrEmpty()

internal fun keyboardPinyinUnits(card: HanziCard, context: Context): List<String> =
    cardSyllables(card,ToneVoices.load(context))?.map { it.marked(it.correctTone) }
        ?.takeIf { it.isNotEmpty() } ?: card.pinyin.trim().split(Regex("[\\s'’]+")).filter(String::isNotBlank)

/** Returns false for unusual or ambiguous readings, leaving the old choices available. */
@Composable
internal fun ToneGridAnswerField(question: TrainingQuestion, checked: String?, soundEnabled: Boolean,
    onAnswer: (String) -> Unit, pronounce: (String) -> Unit, modifier: Modifier): Boolean {
    val context = LocalContext.current
    val voices = remember(context) { ToneVoices.load(context) }
    val syllables = remember(question.card,voices) { cardSyllables(question.card,voices) } ?: return false
    if (syllables.isEmpty()) return false
    var selected by remember(question) { mutableStateOf(List(syllables.size) { -1 }) }
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.padding(horizontal=2.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(question.type.prompt, style = MaterialTheme.typography.titleMedium)
        Text(question.card.hanzi,fontSize = 48.sp)
        Text(question.card.translation,style=MaterialTheme.typography.bodyMedium)
        val listen = question.toneGridLevel != 2 || question.guidedToneGrid
        if (listen && soundEnabled && checked == null) OutlinedButton(onClick={ pronounce(question.card.hanzi) },modifier=Modifier.fillMaxWidth()) {
            Text(tr("Прослушать слово", "Listen to word"))
        }
        Row(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            syllables.forEachIndexed { column, syllable ->
                val labelSize = when {
                    syllables.size >= 5 && syllable.plain.length >= 5 -> 11.sp
                    syllables.size >= 5 -> 13.sp
                    syllables.size == 4 -> 14.sp
                    else -> 16.sp
                }
                Column(Modifier.weight(1f),horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.fillMaxWidth().height(26.dp),contentAlignment = Alignment.Center) {
                        Text(syllable.plain,fontSize=labelSize,maxLines=1,softWrap=false,textAlign=TextAlign.Center)
                    }
                    listOf(1,2,3,4,0).forEach { tone ->
                        val marked = syllable.marked(tone)
                        // A correct dictionary reading is never disabled, even if it is rare.
                        // The neutral tone has no fixed isolated pitch; allow selection
                        // but play no audio until the whole word is checked.
                        val voice = voices[marked] ?: question.card.hanzi.takeIf { tone == syllable.correctTone }
                        val enabled = checked == null && (tone == 0 || voice != null)
                        val click = {
                            selected = selected.toMutableList().also { it[column] = tone }
                            if(soundEnabled && listen && tone != 0) voice?.let(pronounce)
                            Unit
                        }
                        val buttonModifier = Modifier.fillMaxWidth().height(42.dp)
                        if(selected[column] == tone) Button(onClick = click, enabled = enabled, shape=shape,
                            modifier = buttonModifier,contentPadding = PaddingValues(0.dp)) {
                            Text(marked,fontSize=labelSize,maxLines=1,softWrap=false)
                        }
                        else OutlinedButton(onClick = click, enabled = enabled, shape=shape,
                            modifier = buttonModifier,contentPadding = PaddingValues(0.dp)) {
                            Text(marked,fontSize=labelSize,maxLines=1,softWrap=false)
                        }
                    }
                }
            }
        }
        if(checked == null) Button(onClick = {
            val answer = syllables.indices.joinToString(" ") { syllables[it].marked(selected[it]) }
            onAnswer(if(syllables.indices.all { selected[it] == syllables[it].correctTone }) question.correctAnswer else "✗ $answer")
        },enabled = selected.all { it >= 0 },modifier = Modifier.fillMaxWidth()) { Text(tr("Проверить", "Check")) }
        else if (!question.guidedToneGrid || checked == question.correctAnswer)
            Text("${question.card.pinyin}\n${question.card.translation}",style = MaterialTheme.typography.bodyLarge)
    }
    return true
}
