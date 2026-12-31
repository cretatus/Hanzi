package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import ru.kuzmin.hanzi.WritingCharacter
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr

@Composable
internal fun KeyboardAnswerField(question: TrainingQuestion, checked: String?,
    writingCharacters: Map<String, WritingCharacter> = emptyMap(), onHint: () -> Unit = {},
    pronounce: (String) -> Unit = {}, soundEnabled: Boolean = false,
    phraseWords: PhraseWordDisplay = PhraseWordDisplay(), onPhraseCheck: ((Set<String>, String) -> Unit)? = null,
    onAnswer: (String)->Unit) {
    question.keyboardWordTask?.let {
        KeyboardWordAnswerField(question,it,checked,onAnswer,writingCharacters,onHint,pronounce,soundEnabled)
        return
    }
    if (question.type == ExerciseType.KEYBOARD_PHRASE) {
        KeyboardPhraseAnswerField(question, checked, writingCharacters, onPhraseCheck,
            { if (soundEnabled) pronounce(it) }, phraseWords, onAnswer)
        return
    }
    val pinyin = question.type == ExerciseType.KEYBOARD_PINYIN
    val expected = listOf(question.correctAnswer)
    var inputs by remember(question) { mutableStateOf(List(expected.size) { "" }) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        inputs.forEachIndexed { index, value ->
            OutlinedTextField(value, { changed -> inputs = inputs.toMutableList().also { it[index]=changed } },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = checked == null,
                keyboardOptions = KeyboardOptions(keyboardType = if(pinyin) KeyboardType.Ascii else KeyboardType.Text),
                label = { Text(if(pinyin) "Пиньинь" else "Иероглифы") })
        }
        if(pinyin && checked == null) {
            Text("Разделяйте слоги пробелами. После слога выберите тон; ü можно набрать как v.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1,2,3,4,0).forEach { tone -> OutlinedButton(onClick = {
                    inputs = listOf(applyKeyboardTone(inputs.first(),tone))
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                    Text(listOf("5","¯","´","ˇ","` ")[tone], fontSize = 28.sp, lineHeight = 30.sp)
                } }
            }
        }
        if(checked == null) Button(onClick = {
            focus.clearFocus()
            val correct = expected.indices.all { keyboardAnswerKey(expected[it],pinyin) == keyboardAnswerKey(inputs[it],pinyin) }
            onAnswer(if(correct) question.correctAnswer else inputs.joinToString(" | "))
        },enabled = inputs.all(String::isNotBlank),modifier = Modifier.fillMaxWidth()) { Text("Проверить") }
        else Text("Правильный ответ: ${expected.joinToString(" · ")}")
    }
}

@Composable
private fun KeyboardPhraseAnswerField(
    question: TrainingQuestion, checked: String?, writingCharacters: Map<String, WritingCharacter>,
    onPhraseCheck: ((Set<String>, String) -> Unit)?, pronounce: (String) -> Unit, phraseWords: PhraseWordDisplay, onAnswer: (String) -> Unit,
) {
    val task = question.sentenceOrderTask ?: return
    val gaps = remember(task) { task.missingIndices.sorted() }
    var active by remember(question) { mutableIntStateOf(gaps.first()) }
    val inputs = remember(question) { mutableStateMapOf<Int, String>() }
    var hintedGaps by remember(question) { mutableStateOf<Set<Int>>(emptySet()) }
    val entered = inputs[active].orEmpty()
    val expected = task.words[active]
    val focus = LocalFocusManager.current
    val hintIndex = entered.zip(expected).indexOfFirst { (actual, target) -> actual != target }
        .let { if (it < 0) entered.length else it }
    val hintCharacter = expected.getOrNull(hintIndex)?.toString()?.let(writingCharacters::get)
    var hintOpen by remember(question) { mutableStateOf(false) }

    if (checked != null) {
        Text(tr("Правильный ответ: ", "Correct answer: ") + gaps.joinToString(" · ") { task.words[it] })
        return
    }
    PhraseWordRow(task.sourceText, task.words, Modifier.testTag("training.keyboardPhrase.template")) { index, word ->
        if (index !in task.missingIndices) PhraseWordChip(word, phraseWords.info[word], pronounce)
        else FilterChip(selected = index == active, onClick = { active = index },
            modifier = Modifier.testTag("training.keyboardPhrase.gap.$index").semantics { selected = index == active },
            colors = FilterChipDefaults.filterChipColors(containerColor = Color(0xFFDCEFFF),
                selectedContainerColor = Color(0xFFAED7FA), labelColor = Color(0xFF143C5C),
                selectedLabelColor = Color(0xFF143C5C)),
            label = { Text(inputs[index].orEmpty().ifEmpty { "..." }, fontSize = 21.sp) })
    }
    OutlinedTextField(entered, { inputs[active] = it },
        modifier = Modifier.fillMaxWidth().testTag("training.keyboardPhrase.input"), singleLine = true,
        label = { Text(tr("Пропуск ${gaps.indexOf(active) + 1}", "Gap ${gaps.indexOf(active) + 1}")) })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { focus.clearFocus(); hintOpen = true },
            enabled = hintCharacter != null, modifier = Modifier.weight(1f).testTag("training.keyboardPhrase.hint")) {
            Text(tr("Подсказка", "Hint"))
        }
        Button(onClick = {
            focus.clearFocus()
            val correct = gaps.all { keyboardAnswerKey(inputs[it].orEmpty(), false) == keyboardAnswerKey(task.words[it], false) }
            val answer = if (correct) question.correctAnswer else WRONG_KEYBOARD_PREFIX + gaps.joinToString(" | ") { inputs[it].orEmpty() }
            val hintedWords = gaps.filter { it in hintedGaps }.map { task.words[it] }.toSet()
            if (onPhraseCheck != null) onPhraseCheck(hintedWords, answer) else onAnswer(answer)
        }, enabled = gaps.all { !inputs[it].isNullOrBlank() },
            modifier = Modifier.weight(1f).testTag("training.keyboardPhrase.check")) { Text(tr("Проверить", "Check")) }
    }
    if (hintOpen && hintCharacter != null) KeyboardDrawingHint(hintCharacter, { hintOpen = false }) {
        inputs[active] = entered.take(hintIndex) + hintCharacter.hanzi + entered.drop(hintIndex + 1)
        hintedGaps = hintedGaps + active
        pronounce(hintCharacter.hanzi)
    }
}

@Composable
private fun KeyboardDrawingHint(character: WritingCharacter, dismiss: () -> Unit, completed: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(tr("Обведите иероглиф, затем напишите его самостоятельно", "Trace the character, then draw it from memory"))
                WritingAnswerField(character, character.strokes.size, onCompleted = { credit ->
                    if (credit == -1) completed()
                    dismiss()
                }, startWithHint = true)
            }
        }
    }
}

@Composable
private fun KeyboardWordAnswerField(question: TrainingQuestion, task: KeyboardWordTask, checked: String?, onAnswer: (String)->Unit,
    writingCharacters: Map<String, WritingCharacter>, onHint: () -> Unit, pronounce: (String) -> Unit, soundEnabled: Boolean) {
    var inputs by remember(question) { mutableStateOf(List(task.expected.size) { "" }) }
    var active by remember(question) { mutableIntStateOf(0) }
    var hintCharacter by remember(question) { mutableStateOf<WritingCharacter?>(null) }
    val focus = LocalFocusManager.current
    fun change(index: Int, value: String) { inputs = inputs.toMutableList().also { it[index] = value } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (task.pinyin) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                task.visible.forEach { syllable -> Text(syllable,Modifier.weight(1f),fontSize=14.sp,textAlign=TextAlign.Center) }
                inputs.forEachIndexed { index, value ->
                    BasicTextField(value,{ change(index,it) },Modifier.weight(1f).height(44.dp)
                        .border(1.dp,if(active==index && checked==null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,RoundedCornerShape(6.dp))
                        .onFocusChanged { if(it.isFocused) active=index },
                        enabled=checked==null,singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Ascii),
                        textStyle=MaterialTheme.typography.bodyMedium.copy(fontSize=14.sp,textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurface),
                        decorationBox={ inner -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { inner() } })
                }
            }
            if (checked == null) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                listOf(1,2,3,4,0).forEach { tone -> OutlinedButton(onClick={ change(active,applyKeyboardTone(inputs[active],tone)) },
                    modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Text(if (tone == 0) "5" else tone.toString())
                        if (tone != 0) Text(listOf("", "¯", "´", "ˇ", "`")[tone], fontSize = 32.sp, lineHeight = 34.sp)
                    }
                } }
            }
        } else {
            if (!task.advanced) Text(task.visible.joinToString("") + "□".repeat(task.missing.size),fontSize=32.sp)
            OutlinedTextField(inputs[0],{ change(0,it) },Modifier.fillMaxWidth(),enabled=checked==null,singleLine=true)
            if (checked == null) {
                val expected = task.expected.first()
                val entered = inputs[0]
                val nextIndex = entered.zip(expected).indexOfFirst { (actual, target) -> actual != target }
                    .let { if (it < 0) entered.length else it }
                val nextCharacter = expected.getOrNull(nextIndex)?.toString()?.let(writingCharacters::get)
                OutlinedButton(onClick = {
                    focus.clearFocus()
                    onHint()
                    hintCharacter = nextCharacter
                }, enabled = nextCharacter != null, modifier = Modifier.fillMaxWidth()) { Text("Подсказка") }
                hintCharacter?.let { character ->
                    key(character.hanzi, nextIndex) {
                        KeyboardDrawingHint(character, { hintCharacter = null }) {
                            change(0, entered.take(nextIndex) + character.hanzi + entered.drop(nextIndex + 1))
                            if (soundEnabled) pronounce(character.hanzi)
                        }
                    }
                }
            }
        }
        if (checked == null) Button(onClick={
            focus.clearFocus()
            val ok = task.expected.zip(inputs).all { (a,b) -> keyboardAnswerKey(a,task.pinyin)==keyboardAnswerKey(b,task.pinyin) }
            onAnswer(if(ok) question.correctAnswer else WRONG_KEYBOARD_PREFIX+inputs.joinToString(" | "))
        },enabled=inputs.all(String::isNotBlank),modifier=Modifier.fillMaxWidth()) { Text("Проверить") }
        else Text("Правильный ответ: ${task.units.joinToString(if(task.pinyin) " " else "")}")
    }
}
