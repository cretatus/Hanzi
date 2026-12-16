package ru.kuzmin.hanzi.training

fun ScheduledCard.isAvailableForVoluntaryReview(now: Long): Boolean =
    status == CardStatus.MASTERED || status == CardStatus.REVIEW_WAITING && nextReviewAt > now

/** An early review keeps the interval; failure starts a full repair cycle without starting credit. */
fun CardScheduler.answerVoluntaryReview(card: ScheduledCard, correct: Boolean, now: Long): ScheduledCard =
    if (correct) card.copy(
        reviewFirstPending = false,
        totalPresentations = card.totalPresentations + 1,
        totalCorrect = card.totalCorrect + 1,
        globalCorrectStreak = card.globalCorrectStreak + 1,
        nextReviewAt = if (card.reviewIntervalMillis > 0) now + card.reviewIntervalMillis else card.nextReviewAt,
    ) else answer(card.copy(status = CardStatus.LEARNING, cycleCorrect = 0, cycleErrors = 0, reviewFirstPending = false,
        nextReviewAt = 0, learningOrigin = LearningOrigin.REVIEW), false, now)
