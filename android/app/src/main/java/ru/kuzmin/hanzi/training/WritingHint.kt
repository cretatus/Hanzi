package ru.kuzmin.hanzi.training

/** A traced answer loses one cycle credit, without becoming an incorrect answer. */
fun writingHintResult(card: ScheduledCard): ScheduledCard =
    card.copy(cycleCorrect = (card.cycleCorrect - 1).coerceAtLeast(0))
