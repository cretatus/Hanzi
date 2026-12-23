package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.tr

@Composable
private fun <T> FilterChoice(title: String, selected: T, options: List<T>, label: @Composable (T) -> String,
    tag: String = "", onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().then(
                if (tag.isEmpty()) Modifier else Modifier.testTag(tag))) { Text(label(selected)) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option -> DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    onSelect(option); expanded = false
                }) }
            }
        }
    }
}

@Composable
internal fun CardListFilterDialog(initial: CardListFilter, initialQuery: String, onDismiss: () -> Unit,
    onApply: (CardListFilter, String) -> Unit) {
    var query by remember { mutableStateOf(initialQuery) }
    var status by remember { mutableStateOf(initial.status) }
    var searchField by remember { mutableStateOf(initial.searchField) }
    var timer by remember { mutableStateOf(initial.timer) }
    var minHours by remember { mutableStateOf(initial.minHours?.toString().orEmpty()) }
    var maxHours by remember { mutableStateOf(initial.maxHours?.toString().orEmpty()) }
    var minPhrases by remember { mutableStateOf(initial.minPhrases?.toString().orEmpty()) }
    var maxPhrases by remember { mutableStateOf(initial.maxPhrases?.toString().orEmpty()) }
    val minH = minHours.toLongOrNull(); val maxH = maxHours.toLongOrNull()
    val minP = minPhrases.toIntOrNull(); val maxP = maxPhrases.toIntOrNull()
    val valid = (minHours.isEmpty() || minH != null) && (maxHours.isEmpty() || maxH != null) &&
        (minPhrases.isEmpty() || minP != null) && (maxPhrases.isEmpty() || maxP != null) &&
        (minH == null || maxH == null || minH <= maxH) && (minP == null || maxP == null || minP <= maxP)
    @Composable fun number(value: String, change: (String) -> Unit, label: String, modifier: Modifier) {
        OutlinedTextField(value, { text -> if (text.all(Char::isDigit)) change(text) }, modifier = modifier,
            label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(tr("Фильтр карточек", "Filter cards")) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(query, { query = it }, label = { Text(tr("Подстрока", "Contains")) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("cards.filter.query"))
            FilterChoice(tr("Искать в", "Search in"), searchField, CardSearchField.entries, { when (it) {
                CardSearchField.ALL -> tr("Везде", "Everywhere")
                CardSearchField.HANZI -> tr("Иероглифы", "Characters")
                CardSearchField.PINYIN -> tr("Пиньинь", "Pinyin")
                CardSearchField.TRANSLATION -> tr("Перевод", "Translation")
            } }, tag = "cards.filter.searchField") { searchField = it }
            FilterChoice(tr("Статус", "Status"), status, CardListStatus.entries, { when (it) {
                CardListStatus.ANY -> tr("Все", "All"); CardListStatus.NEW -> tr("Новые", "New")
                CardListStatus.LEARNING -> tr("Учатся", "Learning"); CardListStatus.DUE -> tr("Повторить", "Due")
                CardListStatus.LEARNED -> tr("Выучены", "Learned")
            } }) { status = it }
            FilterChoice(tr("Таймер", "Timer"), timer, CardTimerFilter.entries, { when (it) {
                CardTimerFilter.ANY -> tr("Любой", "Any"); CardTimerFilter.NONE -> tr("Без таймера", "No timer")
                CardTimerFilter.DUE -> tr("Истёк", "Expired"); CardTimerFilter.RUNNING -> tr("Идёт", "Running")
                CardTimerFilter.INFINITE -> tr("Бессрочно", "Indefinite")
            } }) { timer = it }
            Text(tr("До повторения, часов (для действующих таймеров)", "Hours until review (running timers)"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number(minHours, { minHours = it }, tr("От", "Min"), Modifier.weight(1f))
                number(maxHours, { maxHours = it }, tr("До", "Max"), Modifier.weight(1f))
            }
            Text(tr("Связанных фраз", "Linked phrases"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number(minPhrases, { minPhrases = it }, tr("От", "Min"), Modifier.weight(1f))
                number(maxPhrases, { maxPhrases = it }, tr("До", "Max"), Modifier.weight(1f))
            }
            if (!valid) Text(tr("Проверьте границы фильтра", "Check filter bounds"), color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(enabled = valid, modifier = Modifier.testTag("cards.filter.apply"), onClick = {
            onApply(CardListFilter(status, timer, minH, maxH, minP, maxP, searchField), query)
        }) { Text(tr("Применить", "Apply")) }
    }, dismissButton = { Row {
        TextButton(onClick = { onApply(CardListFilter(), "") }) { Text(tr("Сбросить", "Reset")) }
        TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) }
    } })
}
