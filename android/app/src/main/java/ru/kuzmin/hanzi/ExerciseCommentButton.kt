package ru.kuzmin.hanzi

import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ru.kuzmin.hanzi.ui.tr
import ru.kuzmin.hanzi.training.AiPromptTemplates
import ru.kuzmin.hanzi.training.renderAiPrompt
import ru.kuzmin.hanzi.training.AiAnswerContext

@Composable
internal fun ExerciseCommentButton(templates: AiPromptTemplates = AiPromptTemplates(),
    answerContext: (() -> AiAnswerContext)? = null, expressions: () -> String) {
    val context = LocalContext.current
    val copiedMessage = tr("Промпт скопирован", "Prompt copied")
    var expanded by remember { mutableStateOf(false) }
    fun copyText(value: String) {
        expanded = false
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Hanzi", value))
        Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
    }
    fun copy(template: String) = copyText(renderAiPrompt(template, expressions()))
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.size(34.dp).testTag("training.ai"),
            shape = CircleShape, contentPadding = PaddingValues(0.dp)) { Text("AI") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(tr("Пояснить выражение", "Explain expression")) },
                modifier = Modifier.testTag("training.ai.explain"), onClick = { copy(templates.explain) })
            DropdownMenuItem(text = { Text(tr("Проверить перевод", "Check translation")) },
                modifier = Modifier.testTag("training.ai.check"), onClick = { copy(templates.check) })
            answerContext?.let { provider ->
                val info = provider()
                DropdownMenuItem(text={ Text("В чём ошибка") },modifier=Modifier.testTag("training.ai.error"),
                    onClick={ copyText(renderAiPrompt(templates.error,provider().answer)) })
                if(info.cardOnly) DropdownMenuItem(text={ Text("Как запомнить") },modifier=Modifier.testTag("training.ai.memory"),
                    onClick={ copyText(renderAiPrompt(templates.memory,provider().hanzi)) })
                if(info.hanzi.isNotBlank()) DropdownMenuItem(text={ Text("Только иероглифы") },modifier=Modifier.testTag("training.ai.hanzi"),
                    onClick={ copyText(provider().hanzi) })
            }
        }
    }
}
