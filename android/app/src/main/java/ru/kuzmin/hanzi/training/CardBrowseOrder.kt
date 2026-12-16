package ru.kuzmin.hanzi.training

/** Stable browsing order; never starts cycles or changes the scheduler state. */
internal fun cardBrowseOrder(ids: List<Long>, schedules: Map<Long, ScheduledCard>, now: Long): List<Long> {
    fun group(id: Long): Int = when (val card = schedules[id]) {
        null -> 3
        else -> when {
            card.status == CardStatus.MASTERED || card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now -> 0
            card.status == CardStatus.LEARNING -> 1
            card.status == CardStatus.REVIEW_WAITING -> 2
            else -> 3
        }
    }
    val due = ids.mapNotNull(schedules::get).filter { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }
    val reviewRank = CardScheduler(SchedulerConfig()).reviewQueueOrder(due)
        .mapIndexed { index, card -> card.cardId to index }.toMap()
    return ids.sortedWith(compareBy<Long> { group(it) }
        .thenByDescending { id -> if (group(id) == 0) {
            schedules[id]?.let { if (it.status == CardStatus.MASTERED) Long.MAX_VALUE else it.nextReviewAt } ?: 0L
        } else 0L }
        .thenBy { id -> if (group(id) == 2) reviewRank[id] ?: Int.MAX_VALUE else 0 })
}

/** Compact remaining timer; round positive sub-minute values up to one minute. */
internal fun cardReviewTimer(remainingMillis: Long, english: Boolean = false): String {
    val minutes = (remainingMillis.coerceAtLeast(0) / 60_000).coerceAtLeast(1)
    val days = minutes / 1440
    val hours = minutes / 60
    val d = if (english) "d" else "д."
    val h = if (english) "h" else "ч"
    val m = if (english) "min" else "мин."
    return when {
        days > 0 -> "$days $d" + if (hours % 24 > 0) " ${hours % 24} $h" else ""
        hours > 0 -> "$hours $h" + if (minutes % 60 > 0) " ${minutes % 60} $m" else ""
        else -> "$minutes $m"
    }
}
