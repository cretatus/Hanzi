package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** Modes differ in policy, never in the underlying scheduling implementation. */
internal enum class CardAnswerMode { ORDINARY, EXTRA_SERIES, CORRECTION, STUDY, DIAGNOSTIC, VOLUNTARY, GUIDED }
internal enum class CardAnswerRoute { INDIVIDUAL, MATCHING, PREPARED_MATCHING, VOLUNTARY, HINT, UNCHANGED, CLEAR_FIRST_REVIEW }

internal fun cardAnswerRoute(mode: CardAnswerMode, card: ScheduledCard, type: ExerciseType,
    correct: Boolean, credit: Int = 1, now: Long, individual: Boolean = true): CardAnswerRoute = when {
    mode == CardAnswerMode.GUIDED -> CardAnswerRoute.UNCHANGED
    mode == CardAnswerMode.VOLUNTARY || mode == CardAnswerMode.DIAGNOSTIC && card.isAvailableForVoluntaryReview(now) -> CardAnswerRoute.VOLUNTARY
    type == ExerciseType.WRITE_HANZI && credit == -1 -> CardAnswerRoute.HINT
    mode == CardAnswerMode.ORDINARY || mode == CardAnswerMode.EXTRA_SERIES -> when {
        type == ExerciseType.SENTENCE_STEPS -> CardAnswerRoute.UNCHANGED // each step already applied
        type == ExerciseType.SENTENCE_TRANSLATION && !correct -> CardAnswerRoute.CLEAR_FIRST_REVIEW
        mode == CardAnswerMode.EXTRA_SERIES && card.status != CardStatus.LEARNING -> CardAnswerRoute.MATCHING
        else -> CardAnswerRoute.INDIVIDUAL
    }
    card.status == CardStatus.LEARNING && individual -> CardAnswerRoute.INDIVIDUAL
    else -> CardAnswerRoute.PREPARED_MATCHING
}
