package ru.kuzmin.hanzi

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.HanziFontComparison
import java.util.zip.GZIPInputStream

internal data class HanziParts(val hanzi: String,val radical: String,val decomposition: String,val definition: String,
    val pinyin: List<String> = emptyList()) {
    val leaves: List<String> get() = decomposition.filter { it in '\u3400'..'\u9fff' || it in '\u2e80'..'\u2fdf' || it in '\u31c0'..'\u31ef' }.map(Char::toString)
    val reliable: Boolean get() = decomposition.isNotEmpty() && decomposition.all {
        it in '\u3400'..'\u9fff' || it in '\u2e80'..'\u2fff' || it in '\u31c0'..'\u31ef' } && leaves.isNotEmpty()
}
internal fun componentSimilarity(first: HanziParts?, second: HanziParts?): Int {
    if (first == null || second == null) return 0
    return first.leaves.toSet().intersect(second.leaves.toSet()).size * 10 +
        (if (first.radical.isNotBlank() && first.radical == second.radical) 5 else 0)
}
internal object ComponentData {
    @Volatile private var cached: Map<String,HanziParts>? = null
    fun load(context: Context): Map<String,HanziParts> = cached ?: synchronized(this) {
        cached ?: run {
            val input = runCatching { context.assets.open("hanzi_components.json") }.getOrElse {
                GZIPInputStream(context.assets.open("hanzi_components.json.gz")) }
            val root = JSONObject(input.bufferedReader().use { it.readText() })
            root.keys().asSequence().associateWith { key -> root.getJSONObject(key).let {
                val readings = it.optJSONArray("pinyin")?.let { values ->
                    List(values.length()) { index -> values.optString(index) }
                }.orEmpty()
                HanziParts(key,it.optString("radical"),it.optString("decomposition"),it.optString("definition").takeUnless { v -> v=="null" }.orEmpty(),readings)
            } }.also { cached=it }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComponentStudy(db: HanziDatabase,set: CardSet,onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Map<String,HanziParts>>(emptyMap()) }
    var characters by remember { mutableStateOf(emptyList<String>()) }
    var query by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf<HanziParts?>(null) }
    var kind by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<String?>(null) }
    var slots by remember { mutableStateOf(SentenceSlots()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(set.id) {
        try {
            val result = withContext(Dispatchers.IO) { ComponentData.load(context) to db.getCards(set.id).flatMap { cardHanziKey(it.hanzi).map(Char::toString) }.distinct() }
            data=result.first; characters=result.second.filter { it in data }
        } catch(e: Exception) { error=e.message }
    }
    val trainingCharacters = remember(characters,data,kind) { characters.filter { char -> when(kind) {
        "component" -> data[char]?.reliable==true
        "assemble" -> data[char]?.reliable==true && (data[char]?.leaves?.size ?: 0)>=2
        else -> true
    } } }
    val entry = if(kind==null) focused else trainingCharacters.getOrNull(index)?.let(data::get)
    val choice = remember(entry,kind,version) {
        if(entry==null) null else {
            val correct = if(kind=="component") entry.leaves.randomOrNull().orEmpty() else entry.radical
            val donors = if(kind=="component") data.values.flatMap { it.leaves } else data.values.map { it.radical }
            correct to ((donors.filter { it.isNotBlank() && it!=correct && (kind!="component" || it !in entry.leaves) }.distinct().shuffled().take(4))+correct).shuffled()
        }
    }
    val task = remember(entry,version,kind,data) { entry?.takeIf { kind == "assemble" && it.reliable && it.leaves.size>=2 }?.let { e ->
        val extras = (data.values.flatMap { it.leaves } + ('\u31c0'..'\u31e3').map(Char::toString))
            .distinct().filterNot { it in e.leaves }.shuffled().take(10)
        SentenceOrderTask(e.leaves,e.leaves.indices.toSet(),(e.leaves.mapIndexed { i,s -> "$i|$s" } +
            extras.mapIndexed { i,s -> "x$i|$s" }).shuffled(),e.decomposition) } }
    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={ if(kind!=null || focused!=null) { kind=null; focused=null; selected=null; slots=SentenceSlots() } else onBack() }) { Text("‹ Назад") }
        Text("Ключи и компоненты",style=MaterialTheme.typography.headlineSmall)
        error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        if(data.isEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Column }
        if(entry!=null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            HanziFontComparison(entry.hanzi,Modifier.fillMaxWidth(),preferredSize=64f)
            if(kind==null) {
                Text("Основной ключ: ${entry.radical}",fontSize=28.sp)
                Text("Структура: ${entry.decomposition}",fontSize=30.sp)
                Text("⿰ — слева направо; ⿱ — сверху вниз; ⿴ — окружение")
                if(entry.definition.isNotBlank()) Text("Справочное значение: ${entry.definition}")
                if(!entry.reliable) Text("Разложение неполное: упражнение по компонентам недоступно.")
                val count = remember(entry,version) { db.studyValue("unit:component:${entry.hanzi}")?.let(::JSONObject)?.optInt("streak") ?: 0 }
                Text("Правильных подряд: $count")
            } else {
                Text("${index+1}/${trainingCharacters.size} · " + when(kind) { "component" -> "Заполните пропуск в структуре"; "assemble" -> "Соберите компоненты по структуре"; else -> "Выберите основной ключ" })
                if(kind=="component" && choice!=null) Text(entry.decomposition.replaceFirst(choice.first,"[_]"),fontSize=30.sp)
                if(kind=="assemble" && task!=null) {
                    if(selected==null) SentenceSlotEditor(task,slots,onChange={ slots=it },
                        pronounce={},speakFixedWords=false)
                    else Text(entry.decomposition,fontSize=30.sp)
                    FlowRow {
                        slots.availableTokens(task.tokens).forEach { token ->
                            OutlinedButton(onClick={ slots=slots.insert(token,task) },enabled=selected==null) {
                                Text(token.substringAfter('|'),fontSize=28.sp)
                            }
                        }
                    }
                    if(selected==null) Button(onClick={ selected=if(task.isCorrect(slots.chosen)) "correct" else "wrong" },enabled=slots.chosen.size==task.answerSize) { Text("Проверить") }
                } else if(choice!=null) choice.second.forEach { value ->
                    OutlinedButton(onClick={ selected=if(value==choice.first) "correct" else "wrong" },enabled=selected==null,modifier=Modifier.fillMaxWidth()) { Text(value,fontSize=30.sp) }
                }
                if(selected!=null) {
                    Text(if(selected=="correct") "Верно" else "Неверно. Ключ: ${entry.radical}; структура: ${entry.decomposition}")
                }
            }
            }
            if(kind!=null && selected!=null) {
                    Button(onClick={
                        if(saving) return@Button
                        saving=true
                        val correct=selected=="correct"
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { db.recordStudyUnit("component:${entry.hanzi}",correct) }
                                if(correct) index++
                                selected=null; slots=SentenceSlots(); version++
                                if(index>=trainingCharacters.size) { kind=null; index=0; focused=null }
                            } catch(e: Exception) { error=e.message }
                            saving=false
                        }
                    },enabled=!saving,modifier=Modifier.fillMaxWidth()) { Text("Далее") }
            }
        } else {
            Text("Словарный ключ и остальные компоненты — разные понятия. Неизвестные части не используются в заданиях.")
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Button(onClick={ kind="radical"; index=0 }) { Text("Ключи") }
                Button(onClick={ kind="component"; index=0 }) { Text("Компоненты") }
                Button(onClick={ kind="assemble"; index=0 }) { Text("Сборка") }
            }
            OutlinedTextField(query,{ query=it },label={ Text("Найти иероглиф") },modifier=Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f)) { items(characters.filter { query.isBlank() || it.contains(query) },key={ it }) { char ->
                TextButton(onClick={ focused=data[char] },modifier=Modifier.fillMaxWidth()) { Text("$char   ${data[char]?.decomposition}",fontSize=26.sp) }
            } }
        }
        Text("Данные: Make Me a Hanzi · LGPL-3.0+",style=MaterialTheme.typography.labelSmall)
    }
}
