package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.TrainingQuestion
import ru.kuzmin.hanzi.training.*

@Composable
internal fun KeyboardAnswerField(question: TrainingQuestion, checked: String?, onAnswer: (String)->Unit) {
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
