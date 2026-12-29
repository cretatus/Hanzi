package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** Matching is repaired by demonstrating the corresponding individual skill. */
internal fun debtExercise(type: ExerciseType): ExerciseType = when (type) {
    ExerciseType.WORD_MATCH -> ExerciseType.HANZI_TO_TRANSLATION
    ExerciseType.WORD_PINYIN_MATCH -> ExerciseType.HANZI_TO_PINYIN
    else -> type
}

internal fun ScheduledCard.withExerciseFailure(type: ExerciseType): ScheduledCard {
    val debt = debtExercise(type)
    return if (debt in exerciseDebts) this else copy(exerciseDebts = exerciseDebts + debt)
}

internal fun ScheduledCard.readyExerciseDebt(config: SchedulerConfig): ExerciseType? =
    exerciseDebts.firstOrNull().takeIf {
        status == CardStatus.LEARNING && cycleCorrect >= (config.correctAnswersPerCycle - 2).coerceAtLeast(0)
    }

internal fun encodeExerciseDebts(debts: List<ExerciseType>): String = debts.distinct().joinToString(",") { it.name }

internal fun decodeExerciseDebts(raw: String?): List<ExerciseType> =
    raw.orEmpty().split(',').mapNotNull { name -> ExerciseType.entries.firstOrNull { it.name == name } }.distinct()

internal fun ScheduledCard.cycleCounterLabel(count: Int): String =
    if (exerciseDebts.isEmpty()) count.toString() else "$count (${exerciseDebts.size})"

/** A priority is earned once per threshold crossing or subsequent group success. */
internal class DebtPriorityQueue(private val required: Int) {
    private val pending = linkedMapOf<Long, Boolean>() // true after an unrelated exercise

    fun earned(before: ScheduledCard?, after: ScheduledCard?, group: Boolean) {
        if (before == null || after == null || after.status != CardStatus.LEARNING ||
            after.exerciseDebts.isEmpty() || after.cycleCorrect < required || after.cycleCorrect <= before.cycleCorrect) return
        if (group || before.cycleCorrect < required) pending.putIfAbsent(after.cardId, false)
    }

    fun finished(involved: Set<Long>) {
        pending.keys.toList().forEach { id -> pending[id] = id !in involved }
    }

    fun order(round: List<Long>, states: Map<Long, ScheduledCard>): List<Long> {
        pending.keys.toList().forEach { id ->
            if (states[id]?.let { it.status == CardStatus.LEARNING && it.exerciseDebts.isNotEmpty() } != true) pending.remove(id)
        }
        val ready = pending.entries.firstOrNull { it.value && it.key in round }?.key
        if (ready != null) return listOf(ready) + round.filterNot { it == ready }
        val other = round.filterNot { pending[it] == false }
        return if (other.isEmpty()) round else other + round.filter { pending[it] == false }
    }

    fun shown(id: Long, type: ExerciseType, state: ScheduledCard?) {
        if (pending[id] == true && state?.exerciseDebts?.contains(type) == true) pending.remove(id)
    }
}
