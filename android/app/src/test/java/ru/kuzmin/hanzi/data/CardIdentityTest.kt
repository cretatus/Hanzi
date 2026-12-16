package ru.kuzmin.hanzi.data

import org.junit.Assert.*
import org.junit.Test

class CardIdentityTest {
    @Test fun spacesUnicodeAndToneNotationDoNotSplitImportedReading() {
        assertEquals("等", cardHanziKey("等1"))
        assertEquals("等", cardHanziKey("等2"))
        assertEquals("ABC2", cardHanziKey("ABC2"))
        assertEquals("děngděng", compactCardPinyin(" děng\t děng\u00a0"))
        for (pinyin in listOf("děng děng", "dēngdèng", "deng3 deng5", "DE\u030cNG DENG")) {
            assertEquals("dengdeng", cardReadingKey(pinyin))
        }
        assertNotEquals(cardReadingKey("hái"), cardReadingKey("huán"))
        assertNotEquals(cardReadingKey("lǜ"), cardReadingKey("lù"))
        assertEquals(cardReadingKey("lǜ"), cardReadingKey("lv4"))
        assertEquals(cardReadingKey("lǜ"), cardReadingKey("lu:4"))
    }
}
