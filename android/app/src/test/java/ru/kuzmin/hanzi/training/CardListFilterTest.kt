package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziCard

class CardListFilterTest {
    @Test fun textSearchUsesOnlySelectedFields() {
        val card = HanziCard(1, "朋友", "péngyou", "Друг", note = "приятель", partOfSpeech = "существительное")
        assertTrue(CardListFilter().matchesText(card, "ПРИЯТЕЛЬ"))
        assertTrue(CardListFilter().matchesText(card, "существ"))
        assertTrue(CardListFilter(searchField = CardSearchField.HANZI).matchesText(card, "友"))
        assertFalse(CardListFilter(searchField = CardSearchField.HANZI).matchesText(card, "друг"))
        assertTrue(CardListFilter(searchField = CardSearchField.PINYIN).matchesText(card, "PÉNG"))
        assertFalse(CardListFilter(searchField = CardSearchField.PINYIN).matchesText(card, "友"))
        assertTrue(CardListFilter(searchField = CardSearchField.TRANSLATION).matchesText(card, "ДРУГ"))
        assertFalse(CardListFilter(searchField = CardSearchField.TRANSLATION).matchesText(card, "приятель"))
        assertTrue(CardListFilter(searchField = CardSearchField.TRANSLATION).matchesText(card, ""))
    }

    @Test fun combinesStatusTimerAndPhraseBounds() {
        val now = 1_000_000L
        val future = ScheduledCard(1, CardStatus.REVIEW_WAITING, nextReviewAt = now + 5 * 3_600_000L)
        val due = future.copy(nextReviewAt = now)
        val filter = CardListFilter(CardListStatus.LEARNED, CardTimerFilter.RUNNING, 4, 5, 2, 4)
        assertTrue(filter.accepts(future, now, 3))
        assertFalse(filter.accepts(future.copy(nextReviewAt = now + 5 * 3_600_000L + 1), now, 3))
        assertFalse(filter.accepts(due, now, 3))
        assertFalse(filter.accepts(future, now, 1))
        assertTrue(CardListFilter(timer = CardTimerFilter.DUE).accepts(due, now, 0))
        assertTrue(CardListFilter(timer = CardTimerFilter.NONE).accepts(null, now, 0))
        assertTrue(CardListFilter(timer = CardTimerFilter.INFINITE).accepts(ScheduledCard(3, CardStatus.MASTERED), now, 0))
    }
}
