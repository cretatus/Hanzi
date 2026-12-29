package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.ScheduledCard

internal const val CYCLE_ADVANCED_IDLE = 30L * 24 * 60 * 60 * 1000

internal fun HanziDatabase.phraseCycleCovered(card: ScheduledCard): Boolean =
    studyValue("cycle-phrase-covered:${card.cardId}") == card.enqueuedAt.toString()

internal fun HanziDatabase.recordPhraseCycleCoverage(cards: Collection<ScheduledCard>) {
    cards.forEach { saveStudyValue("cycle-phrase-covered:${it.cardId}", it.enqueuedAt.toString()) }
}

internal fun HanziDatabase.phraseTypeLastSeen(id: Long, type: ExerciseType): Long =
    studyValue("cycle-phrase-type:$id:${type.name}")?.toLongOrNull() ?: 0L

internal fun HanziDatabase.recordPhraseTypeSeen(id: Long, type: ExerciseType, now: Long) =
    saveStudyValue("cycle-phrase-type:$id:${type.name}", now.toString())

internal fun HanziDatabase.phraseDrawingRemaining(id: Long, now: Long, lastSeen: Long): Int =
    if (lastSeen == 0L || now - lastSeen > CYCLE_ADVANCED_IDLE) 0
    else studyValue("cycle-phrase-drawing:$id")?.toIntOrNull()?.coerceIn(0, 3) ?: 0

internal fun HanziDatabase.recordPhraseDrawingCycle(id: Long, type: ExerciseType, clean: Boolean) {
    val key = "cycle-phrase-drawing:$id"
    when (type) {
        ExerciseType.SENTENCE_STEPS -> saveStudyValue(key, if (clean) "3" else "0")
        ExerciseType.SENTENCE_WRITING -> {
            val remaining = studyValue(key)?.toIntOrNull() ?: 0
            saveStudyValue(key, (remaining - 1).coerceAtLeast(0).toString())
        }
        else -> Unit
    }
}
