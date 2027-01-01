package ru.kuzmin.hanzi

internal fun formatReviewInterval(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "ещё не запускался"
    intervalMillis % (24L * 60 * 60 * 1000) == 0L -> "${intervalMillis / (24L * 60 * 60 * 1000)} дн."
    intervalMillis % (60L * 60 * 1000) == 0L -> "${intervalMillis / (60L * 60 * 1000)} ч"
    else -> "${intervalMillis / (60 * 1000)} мин."
}

internal fun formatReviewIntervalEnglish(intervalMillis: Long): String = when {
    intervalMillis <= 0 -> "not started"
    intervalMillis < 60L * 60 * 1000 -> "${intervalMillis / (60 * 1000)} min"
    intervalMillis < 24L * 60 * 60 * 1000 -> "${intervalMillis / (60 * 60 * 1000)} h"
    else -> "${intervalMillis / (24 * 60 * 60 * 1000)} d"
}
