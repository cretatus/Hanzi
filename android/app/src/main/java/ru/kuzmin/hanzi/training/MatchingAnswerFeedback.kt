package ru.kuzmin.hanzi.training

/** Immediate badge preview while the same answer is being persisted. */
fun pendingMatchingCount(id: Long, counts: Map<Long, Int>, learned: Set<Long>, required: Int,
    pending: Pair<Long, Long>?, reviewStartingCorrectAnswers: Int = minOf(3, (required-1).coerceAtLeast(0))): Int {
    val count = (counts[id] ?: 0).coerceIn(0, if(id in learned) required else (required-1).coerceAtLeast(0))
    if (pending == null || id != pending.first && id != pending.second) return count
    if (pending.first != pending.second) return matchingErrorCount(count,id in learned,reviewStartingCorrectAnswers)
    return if (id in learned) count else (count + 1).coerceAtMost(required)
}

/** Count shown after the same penalty used by the scheduler; also feeds the series balance. */
internal fun matchingErrorCount(count: Int, learned: Boolean, reviewStartingCorrectAnswers: Int): Int =
    if (learned) reviewStartingCorrectAnswers else (count - 1).coerceAtLeast(0)

internal fun matchingErrorLoss(count: Int, learned: Boolean, reviewStartingCorrectAnswers: Int): Int =
    (count - matchingErrorCount(count, learned, reviewStartingCorrectAnswers)).coerceAtLeast(0)
