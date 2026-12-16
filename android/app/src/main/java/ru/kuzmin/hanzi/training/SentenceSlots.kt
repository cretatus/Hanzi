package ru.kuzmin.hanzi.training

/** Filled positions and undo order are separate: insertion need not run left to right. */
data class SentenceSlots(val placed: Map<Int, String> = emptyMap(), val history: List<Int> = emptyList(), val active: Int? = null) {
    val chosen: List<String> get() = placed.toSortedMap().values.toList()
    fun select(index: Int, task: SentenceOrderTask): SentenceSlots {
        if (index !in task.missingIndices) return this
        return if (index in placed) copy(placed = placed - index, history = history - index, active = index)
        else copy(active = if (active == index) null else index)
    }
    fun insert(token: String, task: SentenceOrderTask): SentenceSlots {
        if (token !in task.tokens || token in placed.values) return this
        val empty = task.missingIndices.sorted().filterNot { it in placed }
        val index = active?.takeIf { it in empty } ?: empty.firstOrNull() ?: return this
        return copy(placed = placed + (index to token), history = history + index, active = empty.firstOrNull { it > index })
    }
    fun undo(): SentenceSlots {
        val index = history.lastOrNull() ?: return this
        return copy(placed = placed - index, history = history.dropLast(1), active = index)
    }
}
