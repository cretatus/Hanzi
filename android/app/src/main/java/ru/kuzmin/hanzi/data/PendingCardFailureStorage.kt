package ru.kuzmin.hanzi.data

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import org.json.JSONArray
import ru.kuzmin.hanzi.training.*

private const val PENDING_CARD_FAILURE = "pending_card_failure"

/** A wrong answer or successful debt repair was displayed, but Next was not pressed.
 * The checkpoint survives process death; normal advancement consumes it atomically. */
internal fun HanziDatabase.checkpointCardFailure(question: TrainingQuestion, answer: String,
    credit: Int, mode: CardAnswerMode, config: SchedulerConfig, now: Long, mainSession: Boolean = false,
    history: ExerciseHistoryContext? = null, admitNewPhraseWords: Boolean = false) {
    val correct = answer == question.correctAnswer
    if (question.type.isSequential) return
    val task = question.sentenceOrderTask
    val json = JSONObject().put("card",question.card.id).put("type",question.type.name)
        .put("correct",correct).put("credit",credit).put("mode",mode.name).put("at",now)
        .put("mainSession",mainSession)
        .put("history", JSONObject(answerHistoryDetails(null, history)))
        .put("newPhraseCards", JSONArray(if (admitNewPhraseWords) newPhraseGapCardIds(question) else emptyList<Long>()))
        .put("admitNewPhraseWords", admitNewPhraseWords)
        .put("confused",if(correct || mode == CardAnswerMode.CORRECTION) 0L else question.optionCards[answer]?.id ?: 0L)
        .put("phrase",question.phrase?.id ?: 0L)
        .put("full",task?.isFullAssembly ?: false).put("words",task?.words?.size ?: 2)
        .put("level",task?.difficultyLevel ?: 0)
        .put("gaps",task?.answerSize ?: 1)
        .put("credited",JSONArray(if (correct && question.type == ExerciseType.KEYBOARD_PHRASE && task != null && question.phrase != null)
            getSentenceOrderCreditedCardIds(question.phrase.id,task.missingWords) else emptyList<Long>()))
        .put("writingHanzi",question.writingHanzi)
        .put("toneIndex",question.toneSyllableIndex ?: -1).put("toneLevel",question.toneGridLevel)
        .put("required",config.correctAnswersPerCycle).put("starting",config.reviewStartingCorrectAnswers)
        .put("initial",config.initialIntervalMillis).put("minimum",config.minIntervalMillis)
        .put("maximum",config.maxReviewIntervalMillis).put("divider",config.errorDivider)
        .put("multiplier",config.intervalMultiplier).put("levels",config.queueLevels)
    writableDatabase.insertWithOnConflict("application_settings",null,
        valuesOf("key" to PENDING_CARD_FAILURE,"value" to json.toString()),SQLiteDatabase.CONFLICT_REPLACE)
}

internal fun HanziDatabase.clearPendingCardFailure() {
    writableDatabase.delete("application_settings","key=?",arrayOf(PENDING_CARD_FAILURE))
}

/** Apply an abandoned, already shown answer exactly once before opening another learning session. */
internal fun HanziDatabase.recoverPendingCardFailure(): List<ScheduledCard> = withAnswerTransaction {
    val raw = readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key=?",
        arrayOf(PENDING_CARD_FAILURE)).use { if(it.moveToFirst()) it.getString(0) else null }
        ?: return@withAnswerTransaction emptyList()
    val json = JSONObject(raw)
    val id = json.getLong("card")
    val type = ExerciseType.valueOf(json.getString("type"))
    val mode = CardAnswerMode.valueOf(json.getString("mode"))
    val correct = json.optBoolean("correct",false)
    val old = getScheduledCardsByIds(listOf(id)).singleOrNull()
    clearPendingCardFailure()
    if(old == null) return@withAnswerTransaction emptyList()
    val config = SchedulerConfig(correctAnswersPerCycle=json.getInt("required"),
        reviewStartingCorrectAnswers=json.getInt("starting"), initialIntervalMillis=json.getLong("initial"),
        minIntervalMillis=json.getLong("minimum"), maxReviewIntervalMillis=json.getLong("maximum"),
        errorDivider=json.getDouble("divider"), intervalMultiplier=json.getDouble("multiplier"),
        queueLevels=json.getInt("levels"))
    val scheduler = CardScheduler(config)
    val now = json.getLong("at")
    val newPhraseCards = json.optJSONArray("newPhraseCards")?.let { a -> List(a.length()) { a.getLong(it) } }.orEmpty()
    val admitted = admitAnsweredPhraseWords(newPhraseCards, scheduler, now)
    val related = json.optLong("phrase").takeIf { it > 0 }?.let { phraseId ->
        getRelatedPhrases(id).firstOrNull { it.phrase.id == phraseId }?.phrase
    }
    val history = ExerciseHistoryContext(related, json.optJSONObject("history")?.exerciseProgressSnapshot())
    getCardsByIds(listOf(id)).firstOrNull()?.let {
        recordToneProgress(it,json.optInt("toneIndex",-1).takeIf { n -> n>=0 },json.optInt("toneLevel"),correct,now)
        if (type == ExerciseType.WRITE_HANZI && !correct) json.optString("writingHanzi").takeIf(String::isNotBlank)?.let { glyph -> recordFailedWritingCharacter(it, glyph) }
    }
    val correction = loadDeferredDrillQueue().corrections.firstOrNull()?.takeIf {
        mode == CardAnswerMode.CORRECTION && it.cardId == id
    }
    val mainSession = json.optBoolean("mainSession")
    if(correction != null) return@withAnswerTransaction listOf(commitCardCorrection(correction,type,correct,scheduler,now,
        if(!mainSession) null else if(correct) (getTrainingSession()?.correctStreak ?: 0)+1 else 0))
    val confused = json.optLong("confused").takeIf { it != 0L && it != id }?.let {
        recordConfusedChoice(it,config,now,if(type.descriptor.contextual) ExerciseType.HANZI_TO_TRANSLATION else type)
    }
    // A skipped drawing has UI credit -2, but the normal failure route uses
    // positive credit 1 (the scheduler validates it even on a wrong answer).
    val hint = type == ExerciseType.WRITE_HANZI && json.optInt("credit") == -1
    val credit = if(hint) -1 else if(correct) json.getInt("credit").coerceAtLeast(1)
        else if(type == ExerciseType.KEYBOARD_PINYIN && json.optInt("credit") < 0) json.getInt("credit") else 1
    val credited = json.optJSONArray("credited")?.let { a -> List(a.length()) { a.getLong(it) }.distinct() }.orEmpty()
    val changed = if(correct && type == ExerciseType.KEYBOARD_PHRASE && credited.isNotEmpty()) {
        getScheduledCardsByIds(credited).filter { !json.optBoolean("admitNewPhraseWords") || it.status != CardStatus.NEW }.map { previous ->
            scheduler.answerSharedPhraseWord(prepareConsolidation(previous),now) { active ->
                if(previous.cardId == id) answerIndividual(scheduler,active,true,now,type)
                else scheduler.answer(scheduler.prepareExerciseAnswer(active,type,true),true,now)
            }
        }
    } else listOf(calculateCardAnswer(scheduler,admitted[id] ?: old,correct,now,type,credit,mode))
    val updated = changed.firstOrNull { it.cardId == id } ?: old
    saveScheduledCards(changed)
    if(!hint) changed.forEach { recordAnswer(it.cardId,correct,credit,exerciseType=type.name,answeredAt=now,history=history) }
    if(correct && groupedDebtEvent(type)) recordDebtScenarioSuccess(changed.map { it.cardId }.toSet())
    val phrase = json.optLong("phrase")
    if(phrase > 0L && getPhraseByIdForPendingFailure(phrase)) {
        recordPhraseExerciseResult(phrase,type,correct)
        if(!correct && type in updated.exerciseDebts) {
            val content = readableDatabase.rawQuery("SELECT content FROM dictionary_phrases WHERE id=?",arrayOf(phrase.toString())).use { if(it.moveToFirst()) it.getString(0) else null }
            val card = getCardsByIds(listOf(id)).firstOrNull()
            if(card != null && content != null) recordDebtPhrase(card,type,content)
        }
        if(type == ExerciseType.SENTENCE_ORDER) recordSentenceOrderAnswer(phrase,correct,json.optBoolean("full"),
            json.optInt("words",2),json.optInt("level"))
        if(type == ExerciseType.KEYBOARD_PHRASE) recordKeyboardPhraseAnswer(phrase,json.optInt("gaps",1),json.optInt("words",2),correct)
        if(type == ExerciseType.SENTENCE_TRANSLATION) recordSentenceTranslationAnswer(phrase,correct)
        else if(type.descriptor.contextual || type == ExerciseType.KEYBOARD_PHRASE) recordPhraseAnswer(phrase,correct)
        if(correct && type == ExerciseType.SENTENCE_ORDER) recordAssemblySuccess(phrase,now)
    }
    if(mainSession && !hint) getTrainingSession()?.let { saveTrainingSession(it.copy(correctStreak=if(correct) it.correctStreak+1 else 0)) }
    getScheduledCardsByIds((changed.map { it.cardId } + admitted.keys + listOfNotNull(id,confused?.cardId)).distinct())
}

private fun HanziDatabase.getPhraseByIdForPendingFailure(id: Long): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM dictionary_phrases WHERE id=?",arrayOf(id.toString())).use { it.moveToFirst() }
