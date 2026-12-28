package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** Immediate badge preview while the same answer is being persisted. */
fun pendingMatchingCount(id: Long, counts: Map<Long, Int>, learned: Set<Long>, required: Int,
    pending: Pair<Long, Long>?, reviewStartingCorrectAnswers: Int = minOf(3, (required-1).coerceAtLeast(0))): Int {
    // Outstanding exercise debts can keep an active card in the stack even
    // after its correct-answer count reaches or exceeds the required total.
    val count = if (id in learned) required else (counts[id] ?: 0).coerceAtLeast(0)
    if (pending == null || id != pending.first && id != pending.second) return count
    if (pending.first != pending.second) return matchingErrorCount(count,id in learned,reviewStartingCorrectAnswers)
    return if (id in learned) count else count + 1
}

/** Use the same debt label as individual exercises, including the pending wrong pair. */
internal fun pendingMatchingLabel(id: Long, counts: Map<Long, Int>, learned: Set<Long>, required: Int,
    pending: Pair<Long, Long>?, reviewStartingCorrectAnswers: Int, state: ScheduledCard?,
    type: ExerciseType): String {
    val count = pendingMatchingCount(id, counts, learned, required, pending, reviewStartingCorrectAnswers)
    val shownState = if (state != null && state.status != CardStatus.NEW && pending != null &&
        pending.first != pending.second && (id == pending.first || id == pending.second)) state.withExerciseFailure(type)
        else state
    return shownState?.cycleCounterLabel(count) ?: count.toString()
}

/** Count shown after the same penalty used by the scheduler; also feeds the series balance. */
internal fun matchingErrorCount(count: Int, learned: Boolean, reviewStartingCorrectAnswers: Int): Int =
    if (learned) reviewStartingCorrectAnswers else (count - 1).coerceAtLeast(0)

internal fun matchingErrorLoss(count: Int, learned: Boolean, reviewStartingCorrectAnswers: Int): Int =
    (count - matchingErrorCount(count, learned, reviewStartingCorrectAnswers)).coerceAtLeast(0)
