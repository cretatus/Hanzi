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
        status == CardStatus.LEARNING && cycleCorrect >= config.correctAnswersPerCycle - 1
    }

internal fun encodeExerciseDebts(debts: List<ExerciseType>): String = debts.distinct().joinToString(",") { it.name }

internal fun decodeExerciseDebts(raw: String?): List<ExerciseType> =
    raw.orEmpty().split(',').mapNotNull { name -> ExerciseType.entries.firstOrNull { it.name == name } }.distinct()

internal fun ScheduledCard.cycleCounterLabel(count: Int): String =
    if (exerciseDebts.isEmpty()) count.toString() else "$count (${exerciseDebts.size})"
