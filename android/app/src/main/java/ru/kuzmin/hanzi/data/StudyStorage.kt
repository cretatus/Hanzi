package ru.kuzmin.hanzi.data

import android.content.ContentValues
import org.json.JSONArray
import org.json.JSONObject
import ru.kuzmin.hanzi.training.*

data class StudySession(val program: StudyProgram, val mode: String = "repair", val types: List<ExerciseType> = emptyList(),
    val phase: String = "card", val phraseId: Long = 0, val remainingWords: List<Long> = emptyList(),
    val shownWords: List<Long> = emptyList(), val board: WordMatchingBoard? = null,
    val exerciseFailed: Boolean = false, val typeStep: Int = 0, val revision: Long = 0,
    val boardType: ExerciseType = ExerciseType.WORD_MATCH,
    val rotatePending: Boolean = false,val lastExercise: ExerciseType? = null,
    val lastAnswerKind: String = "",val lastCardId: Long? = null)

fun StudySession.json(): String = JSONObject().apply {
    put("version", 1); put("roots", JSONArray(program.roots)); put("rootIndex", program.rootIndex)
    put("resolved", JSONArray(program.resolved.toList())); put("repairs", JSONArray().apply {
        program.repairs.forEach { r -> put(JSONObject().apply {
            put("cardId", r.cardId); put("step", r.step); put("errors", r.hadErrors)
            put("usedPhrases", JSONArray(r.usedPhrases)); put("retryPhrases", JSONArray(r.retryPhrases))
            put("order", JSONArray(r.order.map { it.name }))
            put("writingCharacters",JSONArray(r.writingCharacters))
        }) }
    })
    put("mode", mode); put("types", JSONArray(types.map { it.name })); put("phase", phase)
    put("phraseId", phraseId); put("remainingWords", JSONArray(remainingWords)); put("shownWords", JSONArray(shownWords))
    board?.let { put("board", JSONObject(matchingBoardJson(it))) }
    put("exerciseFailed", exerciseFailed); put("typeStep", typeStep); put("revision", revision)
    put("boardType", boardType.name)
    put("rotatePending",rotatePending); lastExercise?.let { put("lastExercise",it.name) }
    put("lastAnswerKind",lastAnswerKind); lastCardId?.let { put("lastCardId",it) }
}.toString()

fun parseStudySession(value: String): StudySession? = runCatching {
    val j = JSONObject(value); require(j.getInt("version") == 1)
    fun ids(o: JSONObject, key: String) = o.optJSONArray(key)?.let { a -> List(a.length()) { a.getLong(it) } }.orEmpty()
    fun types(o: JSONObject, key: String) = o.optJSONArray(key)?.let { a -> List(a.length()) { ExerciseType.valueOf(a.getString(it)) } }.orEmpty()
    val repairs = j.getJSONArray("repairs").let { a -> List(a.length()) { i -> a.getJSONObject(i).let { r ->
        RepairItem(r.getLong("cardId"), r.getInt("step"), r.getBoolean("errors"), ids(r, "usedPhrases"), ids(r, "retryPhrases"), types(r, "order"),
            r.optJSONArray("writingCharacters")?.let { chars -> List(chars.length()) { chars.getString(it) } }.orEmpty())
    } } }
    StudySession(StudyProgram(ids(j, "roots"), j.getInt("rootIndex"), repairs, ids(j, "resolved").toSet()),
        j.getString("mode"), types(j, "types"), j.getString("phase"), j.optLong("phraseId"), ids(j, "remainingWords"), ids(j, "shownWords"),
        j.optJSONObject("board")?.let { parseMatchingBoard(it.toString()) }, j.optBoolean("exerciseFailed"), j.optInt("typeStep"), j.optLong("revision"),
        ExerciseType.valueOf(j.optString("boardType", "WORD_MATCH")),j.optBoolean("rotatePending"),
        j.optString("lastExercise").takeIf { it.isNotBlank() }?.let(ExerciseType::valueOf),j.optString("lastAnswerKind"),
        if(j.has("lastCardId")) j.getLong("lastCardId") else null)
}.getOrNull()

fun HanziDatabase.studyValue(key: String): String? = readableDatabase.rawQuery(
    "SELECT value FROM application_settings WHERE key=?", arrayOf("study:$key")).use { if (it.moveToFirst()) it.getString(0) else null }

fun HanziDatabase.saveStudyValue(key: String, value: String?) {
    if (value == null) writableDatabase.delete("application_settings", "key=?", arrayOf("study:$key")) else
        writableDatabase.insertWithOnConflict("application_settings", null, ContentValues().apply {
            put("key", "study:$key"); put("value", value)
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
}

/** Content keys survive system catalogue updates and backup ID remapping. */
private fun studyGrammarKey(content: String): String = "grammar:" + java.security.MessageDigest.getInstance("SHA-256")
    .digest(phraseContentKey(content).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

fun HanziDatabase.saveStudyGrammar(phrase: DictionaryPhrase, tags: Set<String>) =
    saveStudyValue(studyGrammarKey(phrase.content), JSONArray(tags.toList()).toString())

fun HanziDatabase.applyStudyGrammar(phrases: List<DictionaryPhrase>): List<DictionaryPhrase> {
    val overrides = readableDatabase.rawQuery("SELECT key,value FROM application_settings WHERE key LIKE 'study:grammar:%'",null).use { c ->
        buildMap { while(c.moveToNext()) put(c.getString(0).removePrefix("study:"),c.getString(1)) }
    }
    if(overrides.isEmpty()) return phrases
    return phrases.map { phrase ->
        val tags = overrides[studyGrammarKey(phrase.content)]?.let { value -> runCatching {
            val array = JSONArray(value)
            List(array.length()) { array.getString(it) }
        }.getOrNull() }
        if(tags==null) phrase else phrase.copy(construction=withGrammarTags(withoutGrammarTags(phrase.construction),tags))
    }
}

/** Ratios use actual answers, not the current cycle's starting credit. */
fun HanziDatabase.studyRootIds(setId: Long, now: Long): List<Long> = readableDatabase.rawQuery("""
    SELECT c.id FROM cards c JOIN card_set_entries e ON e.card_id=c.id
    JOIN card_scheduler s ON s.card_id=c.id
    LEFT JOIN (SELECT card_id,COUNT(*) n,SUM(1-is_correct) errors,MAX(answered_at) last
        FROM training_answers WHERE answered_at>=? GROUP BY card_id) a ON a.card_id=c.id
    WHERE e.set_id=? AND s.status!='NEW'
    ORDER BY CASE WHEN COALESCE(a.errors,0)>0 THEN 0 WHEN COALESCE(a.n,0)=0 THEN 1 ELSE 2 END,
        COALESCE(1.0*a.errors/a.n,0) DESC,COALESCE(a.errors,0) DESC,COALESCE(a.last,0),c.id
""".trimIndent(), arrayOf((now - 30L*86400000).toString(), setId.toString())).use { c -> buildList { while(c.moveToNext()) add(c.getLong(0)) } }

fun HanziDatabase.studyExerciseHistory(cardId: Long, now: Long, recent: Boolean = true): List<ExerciseAnswerStats> =
    readableDatabase.rawQuery("""SELECT exercise_type,SUM(is_correct),COUNT(*)-SUM(is_correct)
        FROM training_answers WHERE card_id=? AND answered_at>=? AND exercise_type!='CHOICE_CONFUSION'
        GROUP BY exercise_type""", arrayOf(cardId.toString(), if(recent) (now-30L*86400000).toString() else "0")).use { c ->
        buildList { while(c.moveToNext()) add(ExerciseAnswerStats(c.getString(0), c.getInt(1), c.getInt(2))) }
    }

fun HanziDatabase.studyLastTypes(cardId: Long): Map<String,Long> = readableDatabase.rawQuery(
    "SELECT exercise_type,MAX(answered_at) FROM training_answers WHERE card_id=? GROUP BY exercise_type", arrayOf(cardId.toString())).use { c ->
    buildMap { while(c.moveToNext()) put(c.getString(0),c.getLong(1)) }
}

fun HanziDatabase.studyLastPhrases(): Map<Long,Long> = readableDatabase.rawQuery(
    "SELECT phrase_id,last_presented_at FROM phrase_presentations", null).use { c -> buildMap { while(c.moveToNext()) put(c.getLong(0),c.getLong(1)) } }

fun HanziDatabase.recordStudyAnswer(id: Long, correct: Boolean, type: ExerciseType, scheduler: CardScheduler, now: Long,
    key: String, diagnostic: Boolean = false, allowNewPhraseWord: Boolean = false, individual: Boolean = true): ScheduledCard {
    val stored = getScheduledCardsByIds(listOf(id)).single()
    require(stored.status != CardStatus.NEW || allowNewPhraseWord) { "Новые карточки не вводятся этой тренировкой" }
    val old = prepareConsolidation(if(stored.status == CardStatus.NEW) scheduler.beginCycle(stored) else stored)
    val next = if(diagnostic && old.isAvailableForVoluntaryReview(now)) scheduler.answerVoluntaryReview(old, correct, now)
        else if(old.status == CardStatus.LEARNING && individual) answerIndividual(scheduler,old,correct,now,type)
        else scheduler.answerPhraseMatching(old, correct, now)
    saveScheduledCards(listOf(next)); recordAnswer(id, correct, exerciseType=type.name, attemptKey=key)
    return next
}

/** Sessions are local checkpoints; persistent component/grammar counters contain no row IDs. */
fun HanziDatabase.recordStudyUnit(key: String, correct: Boolean) {
    val old = studyValue("unit:$key")?.let(::JSONObject) ?: JSONObject()
    old.put("correct", old.optInt("correct") + if(correct) 1 else 0)
    old.put("errors", old.optInt("errors") + if(correct) 0 else 1)
    old.put("streak", if(correct) old.optInt("streak")+1 else 0)
    saveStudyValue("unit:$key", old.toString())
}

fun StudySession.remap(card: (Long) -> Long?, phrase: (Long) -> Long?): StudySession {
    fun ids(values: Collection<Long>) = values.mapNotNull(card).distinct()
    val roots = program.roots.mapNotNull(card)
    val mappedBoard = board?.let { b -> WordMatchingBoard(ids(b.wordOrder), ids(b.translationOrder), ids(b.matched).toSet()) }
        ?.takeIf { it.valid() && it.wordOrder.size == board?.wordOrder?.size }
    val mappedPhrase = phraseId.takeIf { it > 0 }?.let(phrase) ?: 0
    val missingTask = board != null && mappedBoard == null || phase == "phrase" && mappedPhrase == 0L
    return copy(program = StudyProgram(roots, program.roots.take(program.rootIndex).mapNotNull(card).size,
        program.repairs.mapNotNull { r -> card(r.cardId)?.let { r.copy(cardId=it,
            usedPhrases=r.usedPhrases.mapNotNull(phrase), retryPhrases=r.retryPhrases.mapNotNull(phrase)) } }, ids(program.resolved).toSet()),
        board=mappedBoard, phraseId=mappedPhrase, remainingWords=ids(remainingWords), shownWords=ids(shownWords),
        phase=if(missingTask) "card" else phase,lastCardId=lastCardId?.let(card))
}
