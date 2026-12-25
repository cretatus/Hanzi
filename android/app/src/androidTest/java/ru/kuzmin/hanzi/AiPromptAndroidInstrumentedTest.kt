package ru.kuzmin.hanzi

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.training.*

class AiPromptAndroidInstrumentedTest {
    @Test fun defaultAndCustomPromptsRenderOnAndroid() {
        val context = AiAnswerContext(hanzi="茶", tags=mapOf("translation" to "чай"))
        listOf(DEFAULT_AI_EXPLAIN_TEMPLATE, DEFAULT_AI_CHECK_TEMPLATE,
            DEFAULT_AI_ERROR_TEMPLATE, DEFAULT_AI_MEMORY_TEMPLATE).forEach { template ->
            val result=renderAiPrompt(template,"茶; chá; чай",context)
            assertTrue(result.contains("茶; chá; чай"))
            assertFalse(result.contains("{expressions}"))
        }
        assertEquals("чай: 茶; {unknown}",renderCustomAiPrompt("{translation}: {hanzi}; {unknown}","",context))
    }
}
