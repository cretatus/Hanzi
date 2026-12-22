package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** A repeat is identified by both the card and the exercise that failed. */
data class DeferredDrillItem(val cardId: Long, val exerciseType: ExerciseType)

/** Errors recorded during a series are reserved for a later series. */
data class DeferredDrillQueue(
    val pending: List<DeferredDrillItem> = emptyList(),
    val active: List<DeferredDrillItem> = emptyList(),
    val seriesIds: List<Long>? = null,
    val seriesTotal: Int? = null,
) {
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
