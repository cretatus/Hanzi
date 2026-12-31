package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.ExerciseType.*
import kotlin.random.Random

internal data class PhraseCycleAttempt(val type: ExerciseType, val cards: Set<Long>)

internal const val PHRASE_MATCHING_HISTORY_SIZE = 10

internal fun List<PhraseCycleAttempt>.recentlyMatched(type: ExerciseType): Set<Long> =
    takeLast(PHRASE_MATCHING_HISTORY_SIZE).filter { it.type == type }.flatMap { it.cards }.toSet()

internal fun ExerciseType.isIndividualCycleExercise(): Boolean =
    !descriptor.contextual && !isWordMatching() && this != KEYBOARD_PHRASE

internal fun choosePhraseExercise(
    candidates: Collection<ExerciseType>, readyDebts: Collection<ExerciseType>,
    lastSeen: (ExerciseType) -> Long, drawingUnlocked: Boolean = false,
    keyboardUnlocked: Boolean = false, random: Random = Random.Default,
): ExerciseType? {
    val history = mutableMapOf<ExerciseType, Long>()
    fun seen(type: ExerciseType) = history.getOrPut(type) { lastSeen(type) }
    if (readyDebts.isNotEmpty()) return readyDebts.distinct().shuffled(random).minByOrNull(::seen)
    val base = candidates.shuffled(random).minByOrNull {
        when {
            it == SENTENCE_STEPS && drawingUnlocked -> maxOf(seen(it), seen(SENTENCE_WRITING))
            it == SENTENCE_ORDER && keyboardUnlocked -> maxOf(seen(it), seen(KEYBOARD_PHRASE))
            else -> seen(it)
        }
    }
    return when {
        base == SENTENCE_STEPS && drawingUnlocked -> SENTENCE_WRITING
        base == SENTENCE_ORDER && keyboardUnlocked && random.nextInt(4) != 0 -> KEYBOARD_PHRASE
        else -> base
    }
}

internal fun chooseCycleIndividual(
    candidates: Collection<ExerciseType>, history: List<RotationAnswer>, debt: ExerciseType?,
    unfinishedWriting: Boolean, previous: ExerciseType?, random: Random = Random.Default,
): ExerciseType? {
    if (debt != null && debt in candidates) return debt
    val available = candidates.filter { it != previous }.ifEmpty { candidates.toList() }
    val recent = history.filter { it.independent }.takeLast(10).map { it.type }.toSet()
    if (unfinishedWriting && WRITE_HANZI in available && WRITE_HANZI !in recent) return WRITE_HANZI
    val unseen = available.filter { it !in recent }
    if (unseen.isNotEmpty()) return unseen.random(random)
    if (unfinishedWriting && WRITE_HANZI in available) return WRITE_HANZI
    val lastSeen = history.groupBy { it.type }.mapValues { (_, rows) -> rows.maxOf { it.answeredAt } }
    return available.shuffled(random).minByOrNull { lastSeen[it] ?: 0L }
}

internal fun advancedCycleExercise(
    base: ExerciseType, available: Set<ExerciseType>, history: List<RotationAnswer>,
    evidenceAfter: Long, audio: Boolean, toneCoverage: Boolean, advancedTones: Boolean,
    random: Random = Random.Default,
): ExerciseType {
    fun mastered(type: ExerciseType): Boolean {
        val last = history.filter { it.type == type && it.independent && it.answeredAt > evidenceAfter }.takeLast(3)
        return last.size == 3 && last.all { it.correct }
    }
    val writing = listOf(TRANSLATION_TO_HANZI, PINYIN_TO_HANZI, AUDIO_TO_HANZI)
    val reading = listOf(HANZI_TO_PINYIN, TRANSLATION_TO_PINYIN)
    if (base in writing && KEYBOARD_HANZI in available &&
        writing.filter { audio || it != AUDIO_TO_HANZI }.all(::mastered) && random.nextInt(4) != 0) return KEYBOARD_HANZI
    if (base in reading + listOf(HANZI_TO_TONES, HANZI_TO_TONE_GRID) && KEYBOARD_PINYIN in available &&
        reading.all(::mastered) && toneCoverage && advancedTones && random.nextInt(4) != 0) return KEYBOARD_PINYIN
    return base
}
