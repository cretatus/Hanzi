package ru.kuzmin.hanzi.data

import org.junit.Assert.*
import org.junit.Test

class CardListCsvTest {
    @Test fun roundTripPreservesSeparatorsQuotesNewlinesAndOptionalFields() {
        val rows = listOf(CardListRow("朋友", "péngyou", "друг; приятель, знакомый", "Заметка \"один\"\nВторая строка",
            "существительное", "friend; companion"), CardListRow("好", "hǎo", "хорошо"))
        assertEquals(rows, CardListCsv.decode(CardListCsv.encode(rows)))
    }

    @Test fun minimalImportsNeedOnlyThreeFieldsAndSupportAllExistingSeparators() {
        for (separator in listOf(",", ";", "\t")) {
            assertEquals(listOf(CardListRow("朋友", "péngyou", "друг")),
                CardListCsv.decode("朋友${separator} péngyou${separator} друг\r\n"))
        }
        assertEquals(listOf(CardListRow("朋友", "péngyou", "друг")),
            CardListCsv.decode("translation;ignored;pinyin;hanzi\nдруг;anything;péngyou;朋友"))
        assertEquals(emptyList<CardListRow>(), CardListCsv.decode("hanzi;pinyin;translation\r\n"))
    }

    @Test fun invalidInputRejectsWholeBatchInsteadOfSilentlyDroppingCards() {
        for (source in listOf("朋友;péngyou;друг\n坏;;плохой", "朋友;péngyou;\"незакрыто")) {
            assertTrue(runCatching { CardListCsv.decode(source) }.isFailure)
        }
    }
}
