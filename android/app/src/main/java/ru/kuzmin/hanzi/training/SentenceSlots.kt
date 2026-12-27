package ru.kuzmin.hanzi.training

/** Filled positions and undo order are separate: insertion need not run left to right. */
data class SentenceSlots(val placed: Map<Int, String> = emptyMap(), val history: List<Int> = emptyList(), val active: Int? = null,
    val returnedTokens: List<String> = emptyList()) {
    val chosen: List<String> get() = placed.toSortedMap().values.toList()
    fun isComplete(task: SentenceOrderTask): Boolean = placed.keys == task.missingIndices &&
        placed.values.all { it in task.tokens } && placed.values.toSet().size == placed.size

    fun availableTokens(tokens: List<String>): List<String> =
        (tokens.filterNot { it in returnedTokens } + returnedTokens.filter { it in tokens })
            .filterNot { it in placed.values }

    fun select(index: Int, task: SentenceOrderTask): SentenceSlots {
        if (index !in task.missingIndices) return this
        return if (index in placed) remove(index)
        else copy(active = if (active == index) null else index)
    }
    fun insert(token: String, task: SentenceOrderTask): SentenceSlots {
        if (token !in task.tokens || token in placed.values) return this
        val empty = task.missingIndices.sorted().filterNot { it in placed }
        val index = active?.takeIf { it in empty } ?: empty.firstOrNull() ?: return this
        return copy(placed = placed + (index to token), history = history + index, active = empty.firstOrNull { it > index },
            returnedTokens = returnedTokens - token)
    }
    fun undo(): SentenceSlots {
        val index = history.lastOrNull() ?: return this
        return remove(index)
    }

    private fun remove(index: Int): SentenceSlots {
        val token = placed[index] ?: return this
        return copy(placed = placed - index, history = history - index, active = index,
            returnedTokens = (returnedTokens - token) + token)
    }

    /** Shift towards the nearest empty editable slot; fixed template words stay in place. */
    fun shift(index: Int, direction: Int, task: SentenceOrderTask): SentenceSlots {
        if (index !in placed || direction !in setOf(-1, 1)) return this
        val positions = task.missingIndices.sorted()
        val start = positions.indexOf(index)
        if (start < 0) return this
        var empty = start + direction
        while (empty in positions.indices && positions[empty] in placed) empty += direction
        if (empty !in positions.indices) return this
        val next = placed.toMutableMap()
        val remap = mutableMapOf<Int, Int>()
        while (empty != start) {
            val from = positions[empty - direction]
            val to = positions[empty]
            next[to] = placed.getValue(from)
            remap[from] = to
            empty -= direction
        }
        next.remove(index)
        return copy(placed = next, history = history.map { remap[it] ?: it }, active = index)
    }
}
