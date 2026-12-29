package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.ExerciseType.*
import kotlin.random.Random

internal data class PhraseCycleAttempt(val type: ExerciseType, val cards: Set<Long>)

internal class PhraseCycleRotation {
    private val recent = ArrayDeque<PhraseCycleAttempt>()

    fun record(type: ExerciseType, cards: Collection<Long>) {
        recent.addLast(PhraseCycleAttempt(type, cards.toSet()))
        if (recent.size > 10) recent.removeFirst()
    }

    fun recentlyMatched(type: ExerciseType): Set<Long> =
        recent.filter { it.type == type }.flatMap { it.cards }.toSet()
}

internal fun ExerciseType.isIndividualCycleExercise(): Boolean =
    !descriptor.contextual && !isWordMatching() && this != KEYBOARD_PHRASE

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
