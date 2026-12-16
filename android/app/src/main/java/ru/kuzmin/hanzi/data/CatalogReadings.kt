package ru.kuzmin.hanzi.data

import kotlin.math.abs

/** Match each source sense once, retaining existing IDs even after the old hanzi-only sync. */
internal fun matchCatalogReadings(
    expected: List<String>,
    existing: List<Pair<Long, String>>,
): List<Long?> {
    val unused = existing.indices.toMutableSet()
    val result = MutableList<Long?>(expected.size) { null }
    // Reserve surviving correct readings before repairing collapsed/missing ones.
    expected.forEachIndexed { index, reading ->
        val match = unused.filter { existing[it].second == reading }.minByOrNull { abs(it - index) }
        if (match != null) {
            result[index] = existing[match].first
            unused.remove(match)
        }
    }
    expected.indices.filter { result[it] == null }.forEach { index ->
        val match = unused.minByOrNull { abs(it - index) }
        if (match != null) {
            result[index] = existing[match].first
            unused.remove(match)
        }
    }
    return result
}
