package ru.kuzmin.hanzi

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import ru.kuzmin.hanzi.data.StudyDictionary
import ru.kuzmin.hanzi.ui.tr

@Composable
internal fun StudyOrderEditor(order: List<StudyDictionary>,enabled: Boolean,onChange: (List<StudyDictionary>)->Unit) {
    val current by rememberUpdatedState(order)
    val change by rememberUpdatedState(onChange)
    fun move(id: Long,direction: Int): Boolean {
        val list=current.toMutableList()
        val index=list.indexOfFirst { it.setId==id }
        val next=index+direction
        if(index<0 || next !in list.indices) return false
        val item=list.removeAt(index);list.add(next,item);change(list)
        return true
    }
    Column(Modifier.fillMaxWidth().testTag("mode.studyOrder"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        order.forEachIndexed { index,row -> key(row.setId) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick={ change(current.map { if(it.setId==row.setId) it.copy(enabled=!it.enabled) else it }) },
                enabled=enabled,modifier=Modifier.weight(1f).testTag("mode.studyOrder.${row.setId}")
                    .semantics { selected=row.enabled;customActions=if(enabled) listOf(
                        CustomAccessibilityAction("Выше") { move(row.setId,-1) },
                        CustomAccessibilityAction("Ниже") { move(row.setId,1) }) else emptyList() }
                    ,
                contentPadding=PaddingValues(horizontal=10.dp,vertical=5.dp),
                colors=ButtonDefaults.outlinedButtonColors(containerColor=if(row.enabled)
                    MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
                Text(if(row.enabled) "✓" else "○")
                Spacer(Modifier.width(10.dp))
                Text(row.name,modifier=Modifier.weight(1f))
            }
            OutlinedButton(onClick={ move(row.setId,-1) },enabled=enabled && index>0,
                modifier=Modifier.width(44.dp).testTag("mode.studyOrder.up.${row.setId}"),contentPadding=PaddingValues(0.dp)) { Text("↑") }
            OutlinedButton(onClick={ move(row.setId,1) },enabled=enabled && index<order.lastIndex,
                modifier=Modifier.width(44.dp).testTag("mode.studyOrder.down.${row.setId}"),contentPadding=PaddingValues(0.dp)) { Text("↓") }
            }
        } }
        Text(tr("Нажмите на название, чтобы включить или исключить словарь. Кнопки ↑ и ↓ меняют его с соседним.",
            "Tap a name to include or exclude a dictionary. Use ↑ and ↓ to swap it with its neighbour."),style=MaterialTheme.typography.bodySmall)
    }
}
