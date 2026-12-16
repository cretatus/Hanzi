package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseAnswerStats
import ru.kuzmin.hanzi.data.ExerciseType

/** More errors per actual answer first. Untried, unknown and matching types cannot win. */
fun worstReviewExercise(history: List<ExerciseAnswerStats>, available: Collection<ExerciseType>): ExerciseType? {
    val allowed = available.filterNot { it.isWordMatching() }.associateBy { it.name }
    return history.filter { it.exerciseType in allowed && it.correct.toLong() + it.errors > 0 }
        .maxWithOrNull(Comparator { a, b ->
            val cross = (a.errors.toLong() * (b.correct.toLong() + b.errors))
                .compareTo(b.errors.toLong() * (a.correct.toLong() + a.errors))
            if (cross != 0) cross else {
                val errors = a.errors.compareTo(b.errors)
                if (errors != 0) errors else allowed.getValue(b.exerciseType).ordinal.compareTo(allowed.getValue(a.exerciseType).ordinal)
            }
        })?.let { allowed[it.exerciseType] }
}
