package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.AppLanguage
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.PhraseImportPreview
import ru.kuzmin.hanzi.data.PhraseImportResult
import ru.kuzmin.hanzi.data.parsePhraseImport
import ru.kuzmin.hanzi.data.phraseImportAiPrompt
import ru.kuzmin.hanzi.ui.tr

@Composable
fun PhraseImportDialog(setId: Long, language: AppLanguage, db: HanziDatabase, dismiss: () -> Unit, onImported: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<HanziCard>?>(null) }
    var preview by remember { mutableStateOf<PhraseImportPreview?>(null) }
    var result by remember { mutableStateOf<PhraseImportResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prompt = remember(language) { phraseImportAiPrompt(language) }
    LaunchedEffect(db) {
        try {
            catalog = withContext(Dispatchers.IO) { db.getTextImportCards() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "Не удалось загрузить словарь."
        }
    }
    LaunchedEffect(text, catalog) {
        preview = null
        val available = catalog ?: return@LaunchedEffect
        if (text.isNotBlank()) {
            delay(350)
            preview = withContext(Dispatchers.Default) { parsePhraseImport(text, setId, available) }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(tr("Импорт фраз", "Import phrases")) },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr(
                    "Скопируйте промпт, отправьте его ИИ вместе с китайским текстом и вставьте сюда полученный JSON.",
                    "Copy the prompt, send it to AI with your Chinese text, then paste the resulting JSON here.",
                ))
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(prompt)); copied = true },
                    modifier = Modifier.fillMaxWidth().testTag("dialog.importPhrases.prompt"),
                ) { Text(if (copied) tr("Промпт скопирован", "Prompt copied") else tr("Скопировать промпт для ИИ", "Copy prompt for AI")) }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; preview = null; result = null; error = null },
                    enabled = !busy, label = { Text(tr("JSON с фразами и заданиями", "JSON with phrases and exercises")) },
                    minLines = 5, maxLines = 9,
                    modifier = Modifier.fillMaxWidth().testTag("dialog.importPhrases.text"),
                )
                Text(tr(
                    "Импортируются фразы и все их слова. Существующие карточки связываются со словарём, новые создаются по пиньиню и переводу из words. При повторной загрузке прогресс сохраняется.",
                    "Phrases and all their words are imported together. Existing cards are linked; missing words are created using pinyin and translation from words. Reimport preserves progress.",
                ), style = MaterialTheme.typography.bodySmall)
                if (text.isNotBlank() && preview == null && error == null) Text(tr("Проверка…", "Checking…"))
                preview?.let { parsed ->
                    Text(tr("Готово к импорту: ${parsed.phrases.size} из ${parsed.sourceCount} фраз.",
                        "Ready to import: ${parsed.phrases.size} of ${parsed.sourceCount} phrases."))
                    Text(tr("Новых слов: ${parsed.newWords.size}.", "New words: ${parsed.newWords.size}."))
                    parsed.exerciseCounts.forEach { (type, count) -> Text("${type.title}: $count", style = MaterialTheme.typography.bodySmall) }
                    if (parsed.issues.isNotEmpty()) {
                        Text(tr("Замечания: ${parsed.issues.size}", "Issues: ${parsed.issues.size}"), color = MaterialTheme.colorScheme.error)
                        // Keep every diagnostic accessible, including errors in large imports.
                        Text(parsed.issues.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                result?.let { imported -> Text(tr(
                    "Добавлено фраз: ${imported.added}. Обновлено: ${imported.updated}. Новых слов: ${imported.wordsAdded}.",
                    "Phrases added: ${imported.added}. Updated: ${imported.updated}. New words: ${imported.wordsAdded}.",
                ), color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("dialog.importPhrases.result")) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && result == null && preview?.phrases?.isNotEmpty() == true,
                onClick = {
                    val batch = preview ?: return@Button
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            result = withContext(Dispatchers.IO) { db.importPreparedPhrases(setId, batch.phrases, language.code, batch.newWords, batch.wordReadings) }
                            onImported()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Не удалось импортировать фразы."
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.testTag("dialog.importPhrases.import"),
            ) { Text(if (busy) tr("Импорт…", "Importing…") else tr("Импортировать", "Import")) }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !busy, modifier = Modifier.testTag("dialog.importPhrases.close")) { Text(tr("Закрыть", "Close")) } },
    )
}
