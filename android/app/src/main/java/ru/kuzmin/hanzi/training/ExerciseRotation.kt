package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import kotlin.math.min

/** One direct answer. Ordinals identify distinct user attempts, not affected cards. */
data class RotationAnswer(
    val type: ExerciseType,
    val correct: Boolean,
    val answeredAt: Long,
    val ordinal: Long,
    val independent: Boolean = true,
)

data class RotationDecision(val type: ExerciseType, val reason: String)

/** A phrase is allowed after an individual exercise, or at session start. */
fun phraseAllowedAfter(previous: ExerciseType?): Boolean = previous == null ||
    !(previous.descriptor.contextual || previous == ExerciseType.KEYBOARD_PHRASE || previous.isWordMatching())

data class RotationEvent(val id: Long, val type: String, val attemptKey: String)
data class RotationOrdinals(val byId: Map<Long, Long>, val current: Long)

/** Multiple choices within one board or stepwise sentence are one exercise. */
fun rotationOrdinals(events: List<RotationEvent>): RotationOrdinals {
    val byId = HashMap<Long, Long>()
    val byKey = HashMap<String, Long>()
    val grouped = setOf("WORD_MATCH", "WORD_PINYIN_MATCH", "SENTENCE_STEPS", "SENTENCE_WRITING")
    var ordinal = 0L
    var previousGroup: String? = null
    var groupOrdinal = 0L
    events.forEach { event ->
        val group = event.type.takeIf { it in grouped }
        val position = if (group != null) {
            if (group != previousGroup) groupOrdinal = ++ordinal
            groupOrdinal
        } else {
            val key = event.attemptKey.ifBlank { "answer:${event.id}" }
            byKey.getOrPut(key) { ++ordinal }
        }
        byId[event.id] = position
        previousGroup = group
    }
    return RotationOrdinals(byId, ordinal)
}

/**
 * Priorities are intentionally modest heuristics, not an estimate of knowledge.
 * The caller supplies only exercises that can actually be displayed.
 */
fun selectRotatingExercise(
    available: Collection<ExerciseType>, history: List<RotationAnswer>, now: Long, dayStart: Long,
    currentOrdinal: Long, previousType: ExerciseType? = null,
): RotationDecision? {
    val candidates = available.distinct()
    if (candidates.isEmpty()) return null
    val records = history.filter { it.independent || !it.correct }
        .sortedWith(compareBy<RotationAnswer> { it.answeredAt }.thenBy { it.ordinal })
    val grouped = records.groupBy { it.type }
    val lastType = records.lastOrNull()?.type
    // Older answers outside the bounded global history have no exact attempt
    // ordinal. Do not mistake rows credited to one phrase for separate work.
    fun separated(later: RotationAnswer, earlier: RotationAnswer): Boolean =
        if (later.ordinal <= 0 || earlier.ordinal <= 0)
            later.answeredAt - earlier.answeredAt >= 15 * 60_000L
        else later.ordinal - earlier.ordinal >= 4
    fun progress(type: ExerciseType): Pair<Boolean, Long?> {
        val answers = grouped[type].orEmpty()
        val failure = answers.lastOrNull { !it.correct } ?: return false to null
        val successful = answers.filter { it.correct && it.independent && separated(it, failure) }
        val first = successful.firstOrNull() ?: return true to null
        val second = successful.drop(1).firstOrNull {
            separated(it, first) && it.answeredAt - first.answeredAt >= 15 * 60_000L
        }
        return (second == null) to first.answeredAt
    }
    val cooled = candidates.filter { type ->
        val last = grouped[type]?.lastOrNull()
        last == null || currentOrdinal - last.ordinal >= 4
    }.ifEmpty { candidates.filter { it != lastType }.ifEmpty { candidates } }
    val underLimit = cooled.filter { type ->
        val daily = grouped[type].orEmpty().filter { it.answeredAt >= dayStart }.map { it.ordinal }.distinct().size
        val pending = progress(type).first
        daily < if (pending) 4 else 3
    }.ifEmpty { cooled }
    return underLimit.map { type ->
        val answers = grouped[type].orEmpty()
        val last = answers.lastOrNull()
        val (pending, firstRecovery) = progress(type)
        val ageDays = if (last == null) 0 else ((now - last.answeredAt).coerceAtLeast(0) / 86_400_000L).toInt()
        val needsDelayedCheck = pending && firstRecovery != null && now - firstRecovery < 15 * 60_000L
        val recentErrors = answers.count { !it.correct && now - it.answeredAt in 0..(30L * 86_400_000L) }
        val priority = (when {
            pending && !needsDelayedCheck -> 120 + min(ageDays, 20) + min((recentErrors - 1).coerceAtLeast(0), 4) * 3
            last == null -> when (type) {
                in keyboardTypes -> 115
                in basicTranslationTypes -> 110
                else -> 100
            }
            else -> 20 + min(ageDays, 60)
        }) - if (type == previousType && underLimit.size > 1) 15 else 0
        Triple(type, priority, when {
            pending && !needsDelayedCheck -> "difficulty"
            last == null -> "unseen"
            else -> "due"
        })
    }.maxWithOrNull(compareBy<Triple<ExerciseType, Int, String>> { it.second }
        .thenBy { -(grouped[it.first]?.lastOrNull()?.answeredAt ?: 0L) }
        .thenBy { -it.first.ordinal })?.let { RotationDecision(it.first, it.third) }
}
