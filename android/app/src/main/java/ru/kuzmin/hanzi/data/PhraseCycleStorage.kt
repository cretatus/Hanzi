package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.training.PhraseCycleAttempt
import ru.kuzmin.hanzi.training.PHRASE_MATCHING_HISTORY_SIZE
import ru.kuzmin.hanzi.training.isWordMatching

internal const val CYCLE_ADVANCED_IDLE = 30L * 24 * 60 * 60 * 1000
private const val MATCHING_HISTORY = "cycle-phrase-matching-history"
internal const val PHRASE_MATCHING_HISTORY_SETTINGS_KEY = "study:" + MATCHING_HISTORY

private fun decodeMatchingHistory(raw: String?): List<PhraseCycleAttempt> =
    raw.orEmpty().split(';').mapNotNull { entry ->
        val type = ExerciseType.entries.firstOrNull { it.name == entry.substringBefore(':') }
            ?: return@mapNotNull null
        val cards = entry.substringAfter(':', "").split(',').mapNotNull(String::toLongOrNull).toSet()
        PhraseCycleAttempt(type, cards)
    }.takeLast(PHRASE_MATCHING_HISTORY_SIZE)

private fun encodeMatchingHistory(entries: List<PhraseCycleAttempt>): String =
    entries.takeLast(PHRASE_MATCHING_HISTORY_SIZE).joinToString(";") { "${it.type.name}:${it.cards.joinToString(",")}" }

internal fun HanziDatabase.phraseMatchingHistory(): List<PhraseCycleAttempt> =
    decodeMatchingHistory(studyValue(MATCHING_HISTORY))

/** Call within the transaction that finishes the exercise. One board occupies one place in the history. */
internal fun HanziDatabase.recordPhraseMatchingHistory(type: ExerciseType, cards: Collection<Long> = emptyList()) {
    val ids = if (type.isWordMatching()) cards.toSet() else emptySet()
    saveStudyValue(MATCHING_HISTORY, encodeMatchingHistory(phraseMatchingHistory() + PhraseCycleAttempt(type, ids)))
}

internal fun remapPhraseMatchingHistory(raw: String, mapCardId: (Long) -> Long?): String =
    encodeMatchingHistory(decodeMatchingHistory(raw).map { it.copy(cards = it.cards.mapNotNull(mapCardId).toSet()) })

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
