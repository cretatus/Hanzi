package ru.kuzmin.hanzi.data

import org.json.JSONObject
import ru.kuzmin.hanzi.training.ScheduledCard

enum class ExerciseProgressUnit { WORDS, COMPONENTS, CHARACTERS, STROKES, PAIRS, STEPS, TONES }

data class ExerciseProgressSnapshot(val unit: ExerciseProgressUnit, val reached: Int, val total: Int)

data class ExerciseHistoryContext(
    val phrase: DictionaryPhrase? = null,
    val progress: ExerciseProgressSnapshot? = null,
    val group: String = "",
)

internal data class CardExerciseHistoryItem(
    val type: String,
    val correct: Boolean,
    val cycleCorrect: Int?,
    val debtCount: Int?,
    val progress: ExerciseProgressSnapshot?,
    val phrase: String?,
    val dictionary: String?,
)

internal fun HanziDatabase.answerHistoryDetails(state: ScheduledCard?, context: ExerciseHistoryContext?): String =
    JSONObject().apply {
        state?.let {
            put("score", it.cycleCorrect)
            put("debt", it.exerciseDebts.size)
        }
        context?.progress?.let {
            put("unit", it.unit.name)
            put("reached", it.reached)
            put("total", it.total)
        }
        context?.phrase?.let { phrase ->
            put("phrase", phrase.content)
            readableDatabase.rawQuery("SELECT name FROM card_sets WHERE id=?", arrayOf(phrase.setId.toString())).use {
                if (it.moveToFirst()) put("dictionary", it.getString(0))
            }
        }
    }.toString()

private fun HanziDatabase.recentCardExerciseRows(cardId: Long) =
    readableDatabase.rawQuery("""
        WITH answers AS (
            SELECT id, exercise_type, is_correct, answer_details,
                   CASE WHEN history_group='' THEN 'answer:' || id ELSE 'exercise:' || history_group END AS exercise
            FROM training_answers WHERE card_id=? AND exercise_type<>'CHOICE_CONFUSION'
        ), latest AS (
            SELECT MAX(id) AS last_id, MIN(is_correct) AS correct
            FROM answers GROUP BY exercise ORDER BY last_id DESC LIMIT 10
        )
        SELECT answers.exercise_type, latest.correct, answers.answer_details
        FROM latest JOIN answers ON answers.id=latest.last_id ORDER BY latest.last_id DESC
    """.trimIndent(), arrayOf(cardId.toString()))

internal fun HanziDatabase.recentMatchingTypesByCard(cardIds: Collection<Long>): Map<Long, Set<ExerciseType>> =
    buildMap {
        cardIds.distinct().forEach { cardId ->
            val types = recentCardExerciseRows(cardId).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        when (cursor.getString(0)) {
                            ExerciseType.WORD_MATCH.name -> add(ExerciseType.WORD_MATCH)
                            ExerciseType.WORD_PINYIN_MATCH.name -> add(ExerciseType.WORD_PINYIN_MATCH)
                        }
                    }
                }
            }
            if (types.isNotEmpty()) put(cardId, types)
        }
    }

internal fun HanziDatabase.recentCardExercises(cardId: Long): List<CardExerciseHistoryItem> =
    recentCardExerciseRows(cardId).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val details = runCatching { JSONObject(cursor.getString(2)) }.getOrNull()
                add(cardExerciseHistoryItem(cursor.getString(0), cursor.getInt(1) != 0, details))
            }
        }
    }

private fun cardExerciseHistoryItem(type: String, correct: Boolean, details: JSONObject?) =
    CardExerciseHistoryItem(
        type, correct,
        details?.optInt("score", -1)?.takeIf { it >= 0 },
        details?.optInt("debt", -1)?.takeIf { it >= 0 },
        details?.exerciseProgressSnapshot(),
        details?.optString("phrase")?.takeIf(String::isNotBlank),
        details?.optString("dictionary")?.takeIf(String::isNotBlank),
    )

internal fun JSONObject.exerciseProgressSnapshot(): ExerciseProgressSnapshot? {
    val unit = ExerciseProgressUnit.entries.firstOrNull { it.name == optString("unit") } ?: return null
    val reached = optInt("reached", -1)
    val total = optInt("total", -1)
    if (total <= 0 || reached !in 0..total) return null
    return ExerciseProgressSnapshot(unit, reached, total)
}

internal fun TrainingQuestion.historyContext(placed: List<String> = emptyList()): ExerciseHistoryContext {
    val progress = sentenceOrderTask?.let { task ->
        val unit = when (type) {
            ExerciseType.HANZI_COMPONENTS -> ExerciseProgressUnit.COMPONENTS
            ExerciseType.WORD_ASSEMBLY -> ExerciseProgressUnit.CHARACTERS
            else -> ExerciseProgressUnit.WORDS
        }
        val reached = task.completedTokens(placed).withIndex().count { (index, token) ->
            index in task.missingIndices && token.substringAfter('|') == task.words[index]
        }
        ExerciseProgressSnapshot(unit, reached, task.answerSize)
    } ?: toneGridLevel.takeIf { it > 0 }?.let { ExerciseProgressSnapshot(ExerciseProgressUnit.TONES, it, 2) }
    return ExerciseHistoryContext(phrase, progress)
}

internal fun HanziDatabase.writingHistoryProgress(hanzi: String, total: Int): ExerciseProgressSnapshot {
    val writing = getWritingProgress(hanzi)
    val mastered = if (writing.fullDrawingCorrect) total else writing.masteryStrokes.coerceIn(0, total)
    return ExerciseProgressSnapshot(ExerciseProgressUnit.STROKES, mastered, total)
}
