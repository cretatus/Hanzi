package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.HanziCard

enum class CardListStatus { ANY, NEW, LEARNING, DUE, LEARNED }
enum class CardTimerFilter { ANY, NONE, DUE, RUNNING, INFINITE }
enum class CardSearchField { ALL, HANZI, PINYIN, TRANSLATION }

data class CardListFilter(
    val status: CardListStatus = CardListStatus.ANY,
    val timer: CardTimerFilter = CardTimerFilter.ANY,
    val minHours: Long? = null, val maxHours: Long? = null,
    val minPhrases: Int? = null, val maxPhrases: Int? = null,
    val searchField: CardSearchField = CardSearchField.ALL,
) {
    fun matchesText(card: HanziCard, query: String): Boolean = when (searchField) {
        CardSearchField.ALL -> listOf(card.hanzi, card.pinyin, card.translation, card.partOfSpeech, card.note)
            .any { it.contains(query, ignoreCase = true) }
        CardSearchField.HANZI -> card.hanzi.contains(query, ignoreCase = true)
        CardSearchField.PINYIN -> card.pinyin.contains(query, ignoreCase = true)
        CardSearchField.TRANSLATION -> card.translation.contains(query, ignoreCase = true)
    }

    fun accepts(state: ScheduledCard?, now: Long, phraseCount: Int): Boolean {
        val learned = state?.status == CardStatus.MASTERED || state?.let { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now } == true
        val due = state?.let { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now } == true
        val active = state?.status == CardStatus.LEARNING
        val fresh = state == null || state.status == CardStatus.NEW
        if (!when (status) { CardListStatus.ANY -> true; CardListStatus.NEW -> fresh
            CardListStatus.LEARNING -> active; CardListStatus.DUE -> due; CardListStatus.LEARNED -> learned }) return false
        if (!when (timer) { CardTimerFilter.ANY -> true; CardTimerFilter.NONE -> fresh || active
            CardTimerFilter.DUE -> due; CardTimerFilter.RUNNING -> learned && state?.status == CardStatus.REVIEW_WAITING
            CardTimerFilter.INFINITE -> state?.status == CardStatus.MASTERED }) return false
        if (minHours != null || maxHours != null) {
            if (state?.status != CardStatus.REVIEW_WAITING || state.nextReviewAt <= now) return false
            val remaining = state.nextReviewAt - now
            if (minHours != null && remaining / 3_600_000L < minHours) return false
            if (maxHours != null && (remaining / 3_600_000L > maxHours ||
                    remaining / 3_600_000L == maxHours && remaining % 3_600_000L != 0L)) return false
        }
        return (minPhrases == null || phraseCount >= minPhrases) && (maxPhrases == null || phraseCount <= maxPhrases)
    }
}
