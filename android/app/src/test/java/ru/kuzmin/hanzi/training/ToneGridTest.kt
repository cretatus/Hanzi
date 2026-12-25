package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class ToneGridTest {
    @Test fun splitsAndMarksEachSyllableIncludingNeutralTone() {
        val readings = listOf("nǐ", "hǎo", "ma", "lǜ", "liú", "guó")
        assertEquals(listOf(ToneSyllable("ni",3),ToneSyllable("hao",3),ToneSyllable("ma",0)),
            toneGridSyllables("nǐhǎoma",3,readings))
        assertEquals("liǔ",ToneSyllable("liu",2).marked(3))
        assertEquals("lǖ",ToneSyllable("lü",4).marked(1))
        assertEquals("guo",ToneSyllable("guo",2).marked(0))
    }
}
