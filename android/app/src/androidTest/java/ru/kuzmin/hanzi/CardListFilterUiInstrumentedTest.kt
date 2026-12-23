package ru.kuzmin.hanzi

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.training.CardListFilter
import ru.kuzmin.hanzi.training.CardSearchField

class CardListFilterUiInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    @Test fun substringEnteredInFilterIsReturnedWithTheFilter() {
        var result: Pair<CardListFilter,String>? = null
        rule.setContent { MaterialTheme { CardListFilterDialog(CardListFilter(), "", {}, { filter, query ->
            result = filter to query
        }) } }
        rule.onNodeWithTag("cards.filter.query").performTextInput("друг")
        rule.onNodeWithTag("cards.filter.searchField").performClick()
        rule.onNodeWithText("Перевод").performClick()
        rule.onNodeWithTag("cards.filter.apply").performClick()
        rule.runOnIdle {
            assertEquals("друг", result?.second)
            assertEquals(CardSearchField.TRANSLATION, result?.first?.searchField)
        }
    }
}
