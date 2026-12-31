package ru.kuzmin.hanzi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineSpeechInstrumentedTest {
    @Test fun bundledMandarinModelProcessesSilence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = recognizeReading(context.assets, FloatArray(16_000))
        assertFalse(evaluateSpokenReading(context, SpeechReadingPrompt("你好", "nǐ hǎo"), result).score?.accepted == true)
    }

    @Test fun feedbackUsesSyllablesAndCountsMissedAndExtraSounds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun evaluate(hanzi: String, pinyin: String, recognized: String) =
            evaluateSpokenReading(context, SpeechReadingPrompt(hanzi, pinyin), recognized)
        val word = evaluate("今天", "jīntiān", "金天")
        assertEquals("金天", word.hanzi)
        assertEquals("jīn tiān", word.pinyin)
        assertEquals(100, word.score?.percent)
        assertEquals(0, evaluate("绿", "lǜ", "路").score?.percent)
        val phrase = evaluate("我今天早上去学校。", "wǒ jīntiān zǎoshang qù xuéxiào.", "我今天上去学校")
        assertEquals(7, phrase.score?.matched)
        assertEquals(8, phrase.score?.expectedCount)
        assertEquals(87, phrase.score?.percent)
        assertTrue(phrase.score?.accepted == true)
        val extra = evaluate("今天", "jīntiān", "今天好")
        assertEquals(66, extra.score?.percent)
        assertFalse(extra.score?.accepted == true)
        assertEquals(0, evaluate("今天", "jīntiān", "").score?.percent)
    }
}
