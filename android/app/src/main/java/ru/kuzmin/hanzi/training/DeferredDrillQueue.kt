package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** A repeat is identified by both the card and the exercise that failed. */
data class DeferredDrillItem(val cardId: Long, val exerciseType: ExerciseType)

/** Ordinary training waits for two other answers before checking a matching error. */
data class OrdinaryMatchingRetry(val cardId: Long, val remainingAnswers: Int = 2)

/** A card must pass a scored correction before any unscored guided practice. */
data class CardCorrection(val cardId: Long, val exerciseType: ExerciseType, val guided: Boolean = false)

fun correctionExercise(type: ExerciseType): ExerciseType = type.descriptor.correction

fun shouldStartMatchingDrill(isPhraseTraining: Boolean, enabled: Boolean) = isPhraseTraining && enabled

/** Reserve at most one place for the oldest ready retry, without resetting displaced cards. */
fun prioritizeMatchingRetryStack(stack: List<ScheduledCard>, candidates: Collection<ScheduledCard>,
    retries: List<OrdinaryMatchingRetry>, capacity: Int): List<ScheduledCard> {
    val states = candidates.associateBy { it.cardId }
    val ready = retries.firstOrNull { (it.remainingAnswers == 0 || stack.isEmpty()) &&
        states[it.cardId]?.let { card -> card.status == CardStatus.LEARNING && card.difficultUntil == 0L } == true } ?: return stack
    if (stack.any { it.cardId == ready.cardId }) return stack
    val result = stack.toMutableList()
    if (result.size >= capacity) {
        val protected = retries.mapTo(mutableSetOf()) { it.cardId }
        val victim = result.indexOfLast { it.cardId !in protected }
        if (victim < 0) return stack
        result.removeAt(victim)
    }
    result.add(states.getValue(ready.cardId))
    return result
}

/** Errors recorded during a series are reserved for a later series. */
data class DeferredDrillQueue(
    val pending: List<DeferredDrillItem> = emptyList(),
    val active: List<DeferredDrillItem> = emptyList(),
    val seriesIds: List<Long>? = null,
    val seriesTotal: Int? = null,
    val ordinary: List<OrdinaryMatchingRetry> = emptyList(),
    val corrections: List<CardCorrection> = emptyList(),
) {
    fun recordCorrection(cardId: Long, type: ExerciseType): DeferredDrillQueue =
        if(corrections.any { it.cardId==cardId }) this else copy(corrections=corrections+CardCorrection(cardId,correctionExercise(type)))

    fun correctionAnswered(cardId: Long, correct: Boolean, needsGuided: Boolean): DeferredDrillQueue {
        if(corrections.firstOrNull()?.cardId!=cardId || !correct) return this
        return if(needsGuided) copy(corrections=listOf(corrections.first().copy(guided=true))+corrections.drop(1))
        else finishCorrection(cardId)
    }

    fun finishCorrection(cardId: Long): DeferredDrillQueue = copy(corrections=corrections.filterNot { it.cardId==cardId },
        ordinary=ordinary.filterNot { it.cardId==cardId })
    fun recordOrdinaryMatchingFailure(cardId: Long): DeferredDrillQueue {
        val existing = ordinary.indexOfFirst { it.cardId == cardId }
        val retry = OrdinaryMatchingRetry(cardId)
        return if (existing < 0) copy(ordinary = ordinary + retry)
        else copy(ordinary = ordinary.mapIndexed { index, item -> if (index == existing) retry else item })
    }

    fun afterOrdinaryAnswer(cardId: Long, type: ExerciseType, correct: Boolean,
        learnedIds: Set<Long> = emptySet(), allowEarly: Boolean = false): DeferredDrillQueue {
        val retry = ordinary.firstOrNull { it.cardId == cardId && (it.remainingAnswers == 0 || allowEarly) &&
            type == ExerciseType.HANZI_TO_TRANSLATION }
        val remaining = ordinary.filterNot { it.cardId in learnedIds || it == retry }.map {
            it.copy(remainingAnswers = (it.remainingAnswers - 1).coerceAtLeast(0))
        }
        return copy(ordinary = if (retry != null && !correct && cardId !in learnedIds)
            remaining + OrdinaryMatchingRetry(cardId) else remaining)
    }

    fun recordFailure(item: DeferredDrillItem): DeferredDrillQueue =
        if (item in pending) this else copy(pending = pending + item)

    fun recordSuccess(item: DeferredDrillItem): DeferredDrillQueue =
        copy(pending = pending.filterNot { it == item })

    /** A started series remains recoverable until each repeat is answered. */
    fun beginRepeats(): DeferredDrillQueue =
        if (active.isNotEmpty()) this else copy(pending = emptyList(), active = pending)

    fun beginSeries(ordinaryIds: List<Long>): DeferredDrillQueue {
        if (!seriesIds.isNullOrEmpty()) return this
        return copy(pending = emptyList(), active = pending, seriesIds = pending.map { it.cardId } + ordinaryIds,
            seriesTotal=pending.size+ordinaryIds.size)
    }

    fun finishSeriesAnswer(cardId: Long, type: ExerciseType, correct: Boolean): DeferredDrillQueue {
        val ids = seriesIds ?: return this
        check(ids.firstOrNull() == cardId)
        val firstRepeat = active.firstOrNull()?.takeIf { it.cardId == cardId }
        if (firstRepeat != null) check(firstRepeat.exerciseType == type)
        val item = DeferredDrillItem(cardId, type)
        val next = copy(active = if (firstRepeat == null) active else active.drop(1), seriesIds = ids.drop(1))
        return if (correct) next else next.recordFailure(item)
    }

    fun endSeries(): DeferredDrillQueue = copy(pending = (active + pending).distinct(), seriesIds = null, active = emptyList(),seriesTotal=null)

    fun finishRepeat(item: DeferredDrillItem, correct: Boolean): DeferredDrillQueue {
        if (active.firstOrNull() != item) return this
        val remaining = copy(active = active.drop(1))
        return if (correct) remaining else remaining.recordFailure(item)
    }

    /** Repeats extend the ordinary series instead of displacing its exercises. */
    fun startSeries(ordinary: List<DeferredDrillItem>): Pair<List<DeferredDrillItem>, DeferredDrillQueue> =
        beginRepeats().let { (it.active + ordinary) to it }
}
