package ru.kuzmin.hanzi.training

/** Immediate badge preview while the same answer is being persisted. */
fun pendingMatchingCount(id: Long, counts: Map<Long, Int>, learned: Set<Long>, required: Int,
    pending: Pair<Long, Long>?): Int {
    val count = (counts[id] ?: 0).coerceIn(0, if(id in learned) required else (required-1).coerceAtLeast(0))
    if (pending == null || id != pending.first && id != pending.second) return count
    if (pending.first != pending.second) return 0
    return if (id in learned) count else (count + 1).coerceAtMost(required)
}
