package ru.kuzmin.hanzi.training

/** Display scale only: it never changes the phrase scheduler. */
fun phraseHeaderProgress(level: Int, words: Int, fullyAssembled: Boolean): Int = when {
    words <= 0 -> 0
    fullyAssembled -> words + 1
    level >= (words-3).coerceAtLeast(0) -> words
    else -> (level+1).coerceIn(1,words)
}

data class HeaderWordCounts(val learned: Int, val learning: Int, val fresh: Int, val total: Int)

/** Daily milestones are unique per card, even when an exercise credits it more than once. */
data class DailyWordProgress(val firstLearned: Set<Long> = emptySet(), val repeated: Set<Long> = emptySet(),
    val expired: Set<Long> = emptySet()) {
    val repeatedCount: Int get() = (repeated - firstLearned).size
    val completedCount: Int get() = (firstLearned + repeated).size
    val lossCount: Int get() = expired.size
    val netGrowth: Int get() = completedCount - lossCount
    val balance: Int get() = repeatedCount - lossCount
    val newCount: Int get() = firstLearned.size

    fun withCompletions(first: Set<Long>, review: Set<Long>): DailyWordProgress = copy(
        firstLearned = firstLearned + first,
        repeated = repeated + review,
    )

    fun withReviewReturns(before: Map<Long, ScheduledCard>, after: Map<Long, ScheduledCard>, now: Long): DailyWordProgress =
        copy(expired = expired + after.filter { (id, state) ->
            val original = before[id]
            original != null && original.isAvailableForVoluntaryReview(now) &&
                state.status == CardStatus.LEARNING && state.totalErrors > original.totalErrors
        }.keys)
}

/** Count distinct cards, including one that returned earlier and has a new timer today. */
fun DailyWordProgress.reviewTotal(pending: Set<Long>): Int = (expired + pending).size

fun pendingReviewsAfterAnswer(pending: Set<Long>, after: Map<Long, ScheduledCard>, now: Long, end: Long): Set<Long> =
    (pending - after.keys) + after.filterValues {
        it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now && it.nextReviewAt < end
    }.keys

fun headerWordGroup(state: ScheduledCard, now: Long): Int = when {
    state.isAvailableForVoluntaryReview(now) -> 0
    state.status == CardStatus.LEARNING || state.status == CardStatus.REVIEW_WAITING -> 1
    else -> 2
}

fun HeaderWordCounts.withChanges(before: Map<Long,ScheduledCard>, after: Map<Long,ScheduledCard>,
    dictionaryIds: Set<Long>, now: Long): HeaderWordCounts {
    val counts=intArrayOf(learned,learning,fresh)
    after.forEach { (id,state) -> if(id in dictionaryIds) {
        counts[headerWordGroup(before[id] ?: ScheduledCard(id),now)]--
        counts[headerWordGroup(state,now)]++
    } }
    return HeaderWordCounts(counts[0],counts[1],counts[2],total)
}
