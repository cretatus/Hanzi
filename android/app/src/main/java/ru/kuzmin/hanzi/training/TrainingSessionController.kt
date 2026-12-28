package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.HanziCard
import ru.kuzmin.hanzi.data.TrainingSession
import kotlin.random.Random

/** Session policy kept independent of Compose and of the durable queue implementation. */
internal data class TrainingSessionController(val local: Boolean, val phrases: Boolean,
    val embedded: Boolean, val voluntary: Boolean) {
    val persistsMainSession: Boolean get() = !local && !embedded && !voluntary
    val acceptsOrdinaryRetries: Boolean get() = !embedded && !phrases && !voluntary

    fun snapshot(session: TrainingSession, activeIds: List<Long>): TrainingSession =
        session.copy(activeCardIds = session.activeCardIds ?: activeIds)

    fun readyRetry(queue: DeferredDrillQueue, activeIds: List<Long>): Long? =
        queue.ordinary.firstOrNull { it.cardId in activeIds &&
            (it.remainingAnswers == 0 || activeIds.size == 1) }?.cardId

    fun prioritizeRetry(round: List<Long>, retryId: Long?): List<Long> =
        if (retryId == null) round else listOf(retryId) + round.filterNot { it == retryId }

    /** Ordinary training selects the oldest presentation across the whole active stack. */
    fun continueRound(scheduler: CardScheduler, round: List<Long>, activeIds: List<Long>,
        previous: Long?, random: Random, immediateRetry: Long? = null,
        lastSeen: Map<Long, Long> = emptyMap()): List<Long> {
        val remaining = round.filter { it in activeIds }
        val ordered = if (embedded || phrases || voluntary) remaining.ifEmpty { scheduler.nextRound(activeIds, previous, random) }
        else oldestStackRound(activeIds, remaining, lastSeen, previous)
        return if (immediateRetry != null) listOf(immediateRetry) + ordered.filterNot { it == immediateRetry } else ordered
    }

    fun fixedStack(candidates: Collection<ScheduledCard>, drillIds: List<Long>,
        phraseIds: Set<Long>, capacity: Int): List<ScheduledCard>? = when {
        embedded -> candidates.filter { it.cardId in drillIds && it.status == CardStatus.LEARNING }
        phrases -> candidates.filter { it.cardId in phraseIds }.sortedBy { it.cardId }.take(capacity)
        else -> null
    }

    fun nextCorrection(queue: () -> DeferredDrillQueue, pendingRepair: () -> Long?,
        sequentialInProgress: Boolean, matchingInProgress: Boolean): CardCorrection? {
        if (embedded || voluntary || sequentialInProgress || matchingInProgress) return null
        return queue().corrections.firstOrNull() ?: if (!phrases) {
            pendingRepair()?.let { CardCorrection(it, ExerciseType.HANZI_TO_TRANSLATION) }
        } else null
    }
}

/** Include newly admitted cards immediately; preserve queue order for equal timestamps. */
internal fun oldestStackRound(activeIds: List<Long>, pending: List<Long>, lastSeen: Map<Long, Long>,
    previous: Long? = null): List<Long> {
    val active = activeIds.toSet()
    return (pending + activeIds).distinct().filter { it in active }.sortedWith(
        compareBy<Long> { lastSeen[it] ?: 0L }.thenBy { it == previous })
}

/** Close spellings, readings and translations must not compete in the main stack. */
internal fun trainingStackConflict(left: HanziCard?, right: HanziCard?): Boolean {
    if (left == null || right == null) return false
    fun normalized(text: String) = text.trim().lowercase().replace(Regex("\\s+"), " ")
    fun same(a: String, b: String) = a.isNotBlank() && normalized(a) == normalized(b)
    return same(left.hanzi,right.hanzi) || same(left.pinyin,right.pinyin) || same(left.translation,right.translation)
}
