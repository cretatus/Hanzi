package ru.kuzmin.hanzi.data

/** Count attempts, not linked cards: a single exercise can award several word credits. */
internal data class AnswerCounts(val total: Int, val correct: Int) {
    val errors: Int get() = total - correct
}

/** All views use the same inclusive interval, including the current answer timestamp. */
internal fun HanziDatabase.readAnswerCounts(starts: List<Long>, now: Long): List<AnswerCounts> {
    if (starts.isEmpty()) return emptyList()
    val columns = starts.joinToString(",") { start ->
        "COUNT(CASE WHEN answered_at >= $start THEN 1 END)," +
            "COUNT(CASE WHEN answered_at >= $start AND is_correct=1 THEN 1 END)"
    }
    return readableDatabase.rawQuery("SELECT $columns FROM training_attempts WHERE answered_at BETWEEN ${starts.min()} AND $now",null).use { cursor ->
        cursor.moveToFirst()
        starts.indices.map { index -> AnswerCounts(cursor.getInt(index*2),cursor.getInt(index*2+1)) }
    }
}
