package ru.kuzmin.hanzi.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray

internal fun HanziDatabase.readSpeechWarmupEnabled(): Boolean = readableDatabase.rawQuery(
    "SELECT value FROM application_settings WHERE key = 'speech_warmup_enabled'", null,
).use { cursor -> !cursor.moveToFirst() || cursor.getString(0) != "0" }

internal fun HanziDatabase.readTrainingSettings(): TrainingSettings? = readableDatabase.rawQuery(
    "SELECT known_hsk_level, working_stack_size, auto_pronounce, min_review_interval_millis, study_share, phrase_training_user_texts_only, word_correct_answers_required, phrase_correct_answers_required, review_starting_correct_answers, match_words_after_phrase FROM training_settings WHERE id = 1",
    null,
).use { cursor ->
    if (!cursor.moveToFirst()) null else TrainingSettings(
        cursor.getInt(0), cursor.getInt(1), cursor.getInt(2) != 0, cursor.getLong(3),
        cursor.getDouble(4), cursor.getInt(5) != 0, cursor.getInt(6).coerceIn(1, 10), cursor.getInt(7).coerceIn(1, 10),
        cursor.getInt(8).coerceIn(0, cursor.getInt(6).coerceIn(1, 10) - 1),
        cursor.getInt(9) != 0,
        getSpeechWarmupEnabled(),
        readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='word_exercises_after_matching'", null)
            .use { !it.moveToFirst() || it.getString(0) != "0" },
        readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='hanzi_font_mode'", null)
            .use { ru.kuzmin.hanzi.training.HanziFontMode.fromStored(if (it.moveToFirst()) it.getString(0) else null) },
        getAiPromptTemplates(),
        getDailyCorrectGoal(),
        readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='main_user_phrases'", null)
            .use { it.moveToFirst() && it.getString(0) == "1" },
        studyValue("keyboard-enabled") == "1",
        (studyValue("difficult-limit")?.toIntOrNull() ?: 5).coerceIn(3,10),
        (studyValue("difficult-delay")?.toIntOrNull() ?: 1).coerceIn(1,24),
        (studyValue("matching-distractors")?.toIntOrNull() ?: 2).coerceIn(1,7),
        learnedWordWritingEnabled(),
        studyValue("guided-after-error") != "0",
        debtDelayMinutes(),
        skipNewPhrasesWithLearnedWords = studyValue("skip-new-phrases-with-learned-words") == "1",
        newWordsPerPhrase = (studyValue("new-words-per-phrase")?.toIntOrNull() ?: 0).coerceIn(0, 3),
    )
}

internal fun HanziDatabase.writeTrainingSettings(settings: TrainingSettings) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val replan=db.rawQuery("SELECT study_share,working_stack_size FROM training_settings WHERE id=1",null).use {
            it.moveToFirst() && (it.getDouble(0)!=settings.studyShare || it.getInt(1)!=settings.workingStackSize)
        }
        saveAiPromptTemplates(settings.aiPromptTemplates)
        saveStudyValue("keyboard-enabled", if (settings.keyboardExercisesEnabled) "1" else "0")
        saveStudyValue("skip-new-phrases-with-learned-words", if (settings.skipNewPhrasesWithLearnedWords) "1" else "0")
        saveStudyValue("new-words-per-phrase", settings.newWordsPerPhrase.coerceIn(0, 3).toString())
        saveStudyValue("debt-delay-minutes", settings.debtDelayMinutes.coerceIn(0, 60).toString())
        saveStudyValue("guided-after-error", if (settings.guidedAfterErrorEnabled) "1" else "0")
        if (!settings.guidedAfterErrorEnabled) {
            val scenarios = loadDebtScenarios()
            saveDebtScenarios(scenarios.copy(entries = scenarios.entries.map { it.copy(stage = ru.kuzmin.hanzi.training.DebtStage.REPAIR) }))
        }
        saveStudyValue("difficult-limit", settings.difficultErrorLimit.coerceIn(3,10).toString())
        saveStudyValue("difficult-delay", settings.difficultDelayHours.coerceIn(1,24).toString())
        saveStudyValue("matching-distractors",settings.matchingDistractorPairs.coerceIn(1,7).toString())
        saveStudyValue("learned-word-writing-enabled", if (settings.learnedWordWritingEnabled) "1" else "0")
        db.insertWithOnConflict("application_settings",null,valuesOf(
            "key" to "daily_correct_goal","value" to settings.dailyCorrectGoal.coerceIn(0,9999).toString()),SQLiteDatabase.CONFLICT_REPLACE)
        db.insertWithOnConflict("application_settings", null, valuesOf(
            "key" to "speech_warmup_enabled", "value" to if (settings.speechWarmupEnabled) "1" else "0",
        ), SQLiteDatabase.CONFLICT_REPLACE)
        db.insertWithOnConflict("application_settings", null, valuesOf(
            "key" to "word_exercises_after_matching", "value" to if (settings.wordExercisesAfterMatching) "1" else "0",
        ), SQLiteDatabase.CONFLICT_REPLACE)
        db.insertWithOnConflict("application_settings", null, valuesOf(
            "key" to "hanzi_font_mode", "value" to settings.hanziFontMode.name,
        ), SQLiteDatabase.CONFLICT_REPLACE)
        db.insertWithOnConflict("application_settings", null, valuesOf(
            "key" to "main_user_phrases", "value" to if (settings.includeUserPhrasesInMainTraining) "1" else "0",
        ), SQLiteDatabase.CONFLICT_REPLACE)
        db.insertWithOnConflict("training_settings", null, valuesOf(
            "id" to 1,
            "known_hsk_level" to settings.knownHskLevel,
            "working_stack_size" to settings.workingStackSize,
            "auto_pronounce" to if (settings.autoPronounce) 1 else 0,
            "min_review_interval_millis" to settings.minReviewIntervalMillis,
            "study_share" to settings.studyShare,
            "phrase_training_user_texts_only" to if (settings.phraseTrainingUserTextsOnly) 1 else 0,
            "word_correct_answers_required" to settings.wordCorrectAnswersRequired.coerceIn(1, 10),
            "phrase_correct_answers_required" to settings.phraseCorrectAnswersRequired.coerceIn(1, 10),
            "review_starting_correct_answers" to settings.reviewStartingCorrectAnswers.coerceIn(0, settings.wordCorrectAnswersRequired.coerceIn(1, 10) - 1),
            "match_words_after_phrase" to if (settings.matchWordsAfterPhrase) 1 else 0,
            // This legacy column remains in existing installations but no longer controls a session limit.
            "session_question_limit" to 0,
        ), SQLiteDatabase.CONFLICT_REPLACE)
        if(replan) db.delete("training_session",null,null)
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

internal fun HanziDatabase.readTrainingSession(): TrainingSession? = readableDatabase.rawQuery(
    "SELECT exercise_type, round_card_ids, correct_streak, matching_state FROM training_session WHERE id = 1",
    null,
).use { cursor ->
    if (!cursor.moveToFirst()) return@use null
    val ids = JSONArray(cursor.getString(1)).let { json -> List(json.length()) { json.getLong(it) } }
    TrainingSession(ExerciseType.valueOf(cursor.getString(0)), ids, cursor.getInt(2), parseMatchingBoard(cursor.getString(3)), parsePhraseMatchingQueue(cursor.getString(3)), parseSentenceRetryPhraseId(cursor.getString(3)),parseTrainingStack(cursor.getString(3)))
}

internal fun HanziDatabase.writeTrainingSession(session: TrainingSession) {
    val ids = JSONArray().apply { session.roundCardIds.forEach(::put) }.toString()
    writableDatabase.insertWithOnConflict("training_session", null, valuesOf(
        "id" to 1,
        "exercise_type" to session.exerciseType.name,
        "round_card_ids" to ids,
        "correct_streak" to session.correctStreak,
        "matching_state" to matchingBoardJson(session.matchingBoard, session.phraseMatchingQueue, session.sentenceRetryPhraseId,session.activeCardIds),
    ), SQLiteDatabase.CONFLICT_REPLACE)
}

