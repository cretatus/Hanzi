package ru.kuzmin.hanzi.training

/** Display scale only: it never changes the phrase scheduler. */
fun phraseHeaderProgress(level: Int, words: Int, fullyAssembled: Boolean): Int = when {
    words <= 0 -> 0
    fullyAssembled -> words + 1
    level >= (words-3).coerceAtLeast(0) -> words
    else -> (level+1).coerceIn(1,words)
}

data class HeaderWordCounts(val learned: Int, val learning: Int, val fresh: Int, val total: Int)

fun headerWordGroup(state: ScheduledCard, now: Long): Int = when {
    state.status == CardStatus.REVIEW_WAITING && state.nextReviewAt > now -> 0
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
