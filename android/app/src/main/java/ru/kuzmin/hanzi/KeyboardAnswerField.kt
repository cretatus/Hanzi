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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import ru.kuzmin.hanzi.WritingCharacter
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.*

@Composable
internal fun KeyboardAnswerField(question: TrainingQuestion, checked: String?,
    writingCharacters: Map<String, WritingCharacter> = emptyMap(), onHint: () -> Unit = {},
    pronounce: (String) -> Unit = {}, soundEnabled: Boolean = false, onAnswer: (String)->Unit) {
    question.keyboardWordTask?.let {
        KeyboardWordAnswerField(question,it,checked,onAnswer,writingCharacters,onHint,pronounce,soundEnabled)
        return
    }
    val pinyin = question.type == ExerciseType.KEYBOARD_PINYIN
    val task = question.sentenceOrderTask.takeIf { question.type == ExerciseType.KEYBOARD_PHRASE }
    val expected = task?.let { t -> t.missingIndices.sorted().map { t.words[it] } } ?: listOf(question.correctAnswer)
    var inputs by remember(question) { mutableStateOf(List(expected.size) { "" }) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        inputs.forEachIndexed { index, value ->
            OutlinedTextField(value, { changed -> inputs = inputs.toMutableList().also { it[index]=changed } },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = checked == null,
                keyboardOptions = KeyboardOptions(keyboardType = if(pinyin) KeyboardType.Ascii else KeyboardType.Text),
                label = { Text(if(task != null) "Пропуск ${index+1}" else if(pinyin) "Пиньинь" else "Иероглифы") })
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
                    Dialog(onDismissRequest = { hintCharacter = null }) {
                        Surface(shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text("Обведите иероглиф, затем напишите его самостоятельно")
                                key(character.hanzi, nextIndex) {
                                    WritingAnswerField(character, character.strokes.size, onCompleted = { credit ->
                                        if (credit == -1) {
                                            change(0, entered.take(nextIndex) + character.hanzi + entered.drop(nextIndex + 1))
                                            if (soundEnabled) pronounce(character.hanzi)
                                        }
                                        hintCharacter = null
                                    }, startWithHint = true)
                                }
                            }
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
