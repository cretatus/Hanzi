package ru.kuzmin.hanzi

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import ru.kuzmin.hanzi.data.CardSet
import ru.kuzmin.hanzi.data.StudyDictionary

class DictionaryNameComparatorTest {
    private val comparator = DictionaryNameComparator()

    @Test fun homeUsesSavedOrderIncludesDisabledAndKeepsGeneralLast() {
        val sets = listOf(CardSet(1,"HSK-1","",0), CardSet(2,"Пользовательский","",1),
            CardSet(3,"Extra","",2), CardSet(4,"Общий китайский","",3))
        val order = listOf(StudyDictionary(2,"Пользовательский",false), StudyDictionary(1,"HSK-1"))
        assertEquals(listOf(2L,1L,3L), orderedHomeDictionaries(sets,order).map { it.id })
    }

    @Test fun extraAlwaysFollowsChineseLatinCyrillicAndOtherNames() {
        val expected=listOf("中文","HSK-2","HSK-2.","HSK-2.bbb","Язык","123","Extra")
        assertEquals(expected,expected.reversed().sortedWith(comparator))
    }

    @Test fun shorterPrefixAndPunctuationComeBeforeItsContinuation() {
        val expected = listOf("HSK-2", "HSK-2.", "HSK-2.bbb", "HSK-2aaa", "HSK-3")
        assertEquals(expected, expected.reversed().sortedWith(comparator))
    }

    @Test fun chineseThenLatinThenCyrillicWithAlphabeticalOrderInsideEachGroup() {
        val expected = listOf("中国", "中文", "Alpha", "HSK-2", "Альфа", "Язык")
        assertEquals(expected, expected.reversed().sortedWith(comparator))
    }

    @Test fun russianAlphabetIncludesYoAfterYeAndIgnoresCase() {
        val expected = listOf("Альфа", "ель", "Ёлка", "Жук", "язык")
        assertEquals(expected, expected.reversed().sortedWith(comparator))
        assertEquals(0, comparator.compare("HSK-2", "hsk-2"))
    }

    @Test fun scriptIsDeterminedByFirstLetterEvenAfterANumber() {
        val expected = listOf("1 中文", "1 HSK", "1 Китайский", "123")
        assertEquals(expected, expected.reversed().sortedWith(comparator))
    }

    @Test fun orderingDoesNotDependOnDeviceLanguage() {
        val previous = Locale.getDefault()
        try {
            val expected = listOf("中文", "HSK-2", "HSK-2.", "HSK-2.bbb", "Язык")
            for (locale in listOf(Locale.US, Locale.forLanguageTag("ru"), Locale.CHINA)) {
                Locale.setDefault(locale)
                assertEquals(expected, expected.reversed().sortedWith(DictionaryNameComparator()))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }
}
