package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** A repeat is identified by both the card and the exercise that failed. */
data class DeferredDrillItem(val cardId: Long, val exerciseType: ExerciseType)

/** Ordinary training waits for two other answers before checking a matching error. */
data class OrdinaryMatchingRetry(val cardId: Long, val remainingAnswers: Int = 2)

/** A card must pass a scored correction before any unscored guided practice. */
data class CardCorrection(val cardId: Long, val exerciseType: ExerciseType, val guided: Boolean = false,
    val failedType: ExerciseType? = null)

fun correctionExercise(type: ExerciseType): ExerciseType = type.descriptor.correction.takeUnless { it == type }
    ?: if (type == ExerciseType.HANZI_TO_TRANSLATION) ExerciseType.HANZI_TO_PINYIN else ExerciseType.HANZI_TO_TRANSLATION

/** Fallbacks also differ from the failed task; no contextual or group exercise is eligible. */
internal fun correctionExercise(correction: CardCorrection, available: (ExerciseType) -> Boolean): ExerciseType =
    (listOf(correction.exerciseType, ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN) +
        listOf(ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN)).first {
        it != correction.failedType && !it.descriptor.contextual && it.descriptor.form != ExerciseForm.MATCHING && available(it)
    }

fun shouldStartMatchingDrill(isPhraseTraining: Boolean, enabled: Boolean) = isPhraseTraining && enabled

/** A required retry enlarges a full stack instead of displacing an unfinished word. */
fun prioritizeMatchingRetryStack(stack: List<ScheduledCard>, candidates: Collection<ScheduledCard>,
    retries: List<OrdinaryMatchingRetry>, capacity: Int): List<ScheduledCard> {
    val states = candidates.associateBy { it.cardId }
    val ready = retries.firstOrNull { (it.remainingAnswers == 0 || stack.isEmpty()) &&
        states[it.cardId]?.let { card -> card.status == CardStatus.LEARNING && card.difficultUntil == 0L } == true } ?: return stack
    if (stack.any { it.cardId == ready.cardId }) return stack
    val result = stack.toMutableList()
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
    /** Errors temporarily enlarge the current session's word stack, never replacing another word. */
    val stackFailures: List<Long> = emptyList(),
) {
    fun includeStackFailure(cardId: Long): DeferredDrillQueue =
        if (cardId in stackFailures) this else copy(stackFailures=stackFailures+cardId)

    fun recordCorrection(cardId: Long, type: ExerciseType): DeferredDrillQueue =
        if(corrections.any { it.cardId==cardId }) this else copy(corrections=corrections+CardCorrection(cardId,correctionExercise(type),failedType=type))

    fun correctionFailed(cardId: Long, type: ExerciseType): DeferredDrillQueue = copy(corrections=corrections.map {
        if (it.cardId == cardId) it.copy(exerciseType=correctionExercise(type),failedType=type) else it
    })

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

    fun retainSeriesCards(allowed: Set<Long>): DeferredDrillQueue {
        val ids = seriesIds ?: return this
        val remaining = ids.filter { it in allowed }
        return copy(seriesIds = remaining, active = active.filter { it.cardId in allowed },
            seriesTotal = seriesTotal?.minus(ids.size - remaining.size))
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
