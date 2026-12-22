package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard

fun wordChoiceDetails(type: ExerciseType, card: HanziCard): String = when (type) {
    ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.PINYIN_TO_TRANSLATION, ExerciseType.AUDIO_TO_TRANSLATION ->
        "${card.hanzi} · ${card.pinyin}"
    ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_PINYIN -> "${card.hanzi} · ${card.translation}"
    ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.PINYIN_TO_HANZI, ExerciseType.AUDIO_TO_HANZI ->
        "${card.pinyin} · ${card.translation}"
    else -> ""
}

/** Confusing a distractor is weaker evidence than failing its own exercise. */
fun confusedChoiceResult(card: ScheduledCard, config: SchedulerConfig, now: Long): ScheduledCard {
    if (card.status == CardStatus.NEW) return card // Never enrol a zero-credit distractor.
    val learned = card.isAvailableForVoluntaryReview(now)
    val active = if (card.status == CardStatus.REVIEW_WAITING && !learned) CardScheduler(config).beginCycle(card) else card
    return active.copy(
        status = CardStatus.LEARNING,
        cycleCorrect = if (learned) config.reviewStartingCorrectAnswers else (active.cycleCorrect - 1).coerceAtLeast(0),
        cycleErrors = if (learned) 1 else active.cycleErrors + 1,
        globalCorrectStreak = 0,
        nextReviewAt = 0,
        learningOrigin = if (learned) LearningOrigin.REVIEW else active.learningOrigin,
        reviewFirstPending = learned || active.reviewFirstPending,
        totalPresentations = active.totalPresentations + 1,
        totalErrors = active.totalErrors + 1,
        cleanCycles = 0,
        consolidationStep = 0,
        reviewIntervalMillis = 0,
        repeatLevel = 0,
    )
}
