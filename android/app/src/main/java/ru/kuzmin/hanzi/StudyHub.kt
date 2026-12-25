package ru.kuzmin.hanzi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

private data class StudyRequest(val mode: String,val types: List<ExerciseType>,val family: String="")

@Composable
internal fun StudyHub(db: HanziDatabase,set: CardSet,settings: TrainingSettings,onBack: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    var request by remember { mutableStateOf<StudyRequest?>(null) }
    var selectedTypes by remember { mutableStateOf(setOf(ExerciseType.HANZI_TO_TONES)) }
    var groups by remember { mutableStateOf(emptyList<Pair<String,Int>>()) }
    var phrases by remember { mutableStateOf(emptyList<DictionaryPhrase>()) }
    var pattern by remember { mutableStateOf<GrammarPattern?>(null) }
    var confirmed by remember { mutableStateOf(emptySet<Long>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun localPhrases(): List<DictionaryPhrase> {
        val ids=db.getSetCardIds(set.id)
        return db.applyStudyGrammar(db.getContextTrainingPhrases(set.id)).filter { phrase -> phrase.linkedCardIds.any { it in ids } }
    }
    BackHandler(enabled=request!=null || page!=0) { if(request!=null) request=null else { page=0; pattern=null } }
    LaunchedEffect(set.id) {
        val result = withContext(Dispatchers.IO) {
            val known = db.studyRootIds(set.id,System.currentTimeMillis()).toSet()
            val cards = db.getCards(set.id).filter { it.id in known }
            val families = cards.flatMap { card -> cardHanziKey(card.hanzi).map(Char::toString).distinct() }
                .groupingBy { it }.eachCount().filterValues { it>=2 }.toList().sortedByDescending { it.second }
            families to localPhrases()
        }
        groups=result.first; phrases=result.second
    }
    request?.let { r -> StudyScreen(db,set,settings,r.mode,r.types,r.family) { request=null }; return }
    if(page==4) { ComponentStudy(db,set) { page=0 }; return }
    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={ if(page==0) onBack() else { page=0; pattern=null } }) { Text("‹ Назад") }
        Text("Тренировки · ${set.name}",style=MaterialTheme.typography.headlineSmall)
        error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        when(page) {
            0 -> {
                Text("Жёлтые и зелёные слова. Новые карточки не используются как отвлекающие.")
                Button(onClick={ request=StudyRequest("repair",emptyList()) },modifier=Modifier.fillMaxWidth().testTag("study.repair")) { Text("Проверка и проработка") }
                Button(onClick={ page=1 },modifier=Modifier.fillMaxWidth().testTag("study.types")) { Text("По видам упражнений") }
                Button(onClick={ page=2 },modifier=Modifier.fillMaxWidth().testTag("study.families")) { Text("Слова с общим иероглифом") }
                Button(onClick={ page=3 },modifier=Modifier.fillMaxWidth().testTag("study.grammar")) { Text("Грамматические конструкции") }
                Button(onClick={ page=4 },modifier=Modifier.fillMaxWidth().testTag("study.components")) { Text("Ключи и компоненты") }
            }
            1 -> {
                Text("Только выбранные типы. Недоступные для карточки типы пропускаются. Автоматические цепочки после фраз отключены.")
    val choices = listOf(ExerciseType.HANZI_TO_TONES,ExerciseType.HANZI_TO_TONE_GRID,ExerciseType.HANZI_TO_TRANSLATION,ExerciseType.HANZI_TO_PINYIN,
                    ExerciseType.TRANSLATION_TO_HANZI,ExerciseType.TRANSLATION_TO_PINYIN,ExerciseType.PINYIN_TO_HANZI,
                    ExerciseType.PINYIN_TO_TRANSLATION,ExerciseType.AUDIO_TO_HANZI,ExerciseType.AUDIO_TO_TRANSLATION,
                    ExerciseType.WRITE_HANZI,ExerciseType.WORD_ASSEMBLY,ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH,ExerciseType.SENTENCE_ORDER)
                LazyColumn(Modifier.weight(1f)) { items(choices) { type -> Row {
                    Checkbox(checked=type in selectedTypes,onCheckedChange={ selectedTypes=if(it) selectedTypes+type else selectedTypes-type })
                    TextButton(onClick={ selectedTypes=if(type in selectedTypes) selectedTypes-type else selectedTypes+type }) { Text(type.title) }
                } } }
                Button(onClick={ request=StudyRequest("types",choices.filter { it in selectedTypes }) },enabled=selectedTypes.isNotEmpty(),modifier=Modifier.fillMaxWidth()) { Text("Начать / продолжить") }
            }
            2 -> {
                Text("Сопоставление знакомых слов одной семьи. Каждая пара относится к выбранному общему иероглифу.")
                if(groups.isEmpty()) Text("Пока нет групп из двух знакомых слов. Сначала начните обычное обучение.")
                LazyColumn(Modifier.weight(1f)) { items(groups,key={ it.first }) { (char,count) ->
                    OutlinedButton(onClick={ request=StudyRequest("family",listOf(ExerciseType.WORD_MATCH),char) },modifier=Modifier.fillMaxWidth()) { Text("$char · $count слов") }
                } }
            }
            3 -> {
                val p = pattern
                if(p==null) {
                    Text("Автоматический поиск предлагает кандидатов. Перед тренировкой подтвердите, что конструкция действительно используется.")
                    LazyColumn(Modifier.weight(1f)) { items(GRAMMAR_PATTERNS,key={ it.id }) { item ->
                        val count = phrases.count { item.id in grammarTags(it.construction) || item.detection.containsMatchIn(it.content) }
                        OutlinedButton(onClick={ pattern=item; confirmed=phrases.filter { item.id in grammarTags(it.construction) }.mapTo(hashSetOf()) { it.id } },modifier=Modifier.fillMaxWidth()) { Text("${item.title} · $count фраз") }
                    } }
                } else {
                    Text(p.title,style=MaterialTheme.typography.titleLarge); Text(p.explanation)
                    val candidates = phrases.filter { p.id in grammarTags(it.construction) || p.detection.containsMatchIn(it.content) }
                    LazyColumn(Modifier.weight(1f)) { items(candidates,key={ it.id }) { phrase -> Row {
                        Checkbox(checked=phrase.id in confirmed,enabled=!saving,onCheckedChange={ confirmed=if(it) confirmed+phrase.id else confirmed-phrase.id })
                        Column { Text(phrase.content); Text(phrase.translation,style=MaterialTheme.typography.bodySmall) }
                    } } }
                    Button(onClick={
                        saving=true; error=null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { db.withAnswerTransaction {
                                    candidates.forEach { phrase ->
                                        val tags = if(phrase.id in confirmed) withGrammarTags(phrase.construction,listOf(p.id))
                                            else phrase.construction.replace("[grammar:${p.id}]","").trim()
                                        db.saveStudyGrammar(phrase,grammarTags(tags))
                                        if(tags!=phrase.construction) db.savePhrase(phrase.copy(construction=tags),phrase.linkedCardIds)
                                    }
                                } }
                                phrases=withContext(Dispatchers.IO) { localPhrases() }
                                request=StudyRequest("grammar:${p.id}",listOf(ExerciseType.SENTENCE_ORDER))
                            } catch(e: Exception) { error=e.message }
                            saving=false
                        }
                    },enabled=confirmed.isNotEmpty() && !saving,modifier=Modifier.fillMaxWidth()) { Text("Сохранить метки и тренироваться") }
                }
            }
        }
    }
}
