package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class HanziFontsTest {
    @Test fun firstCorrectAnswerUnlocksMixedStyleButForcedModesAlwaysApply() {
        for (random in listOf(false, true)) {
            assertFalse(handwrittenHanzi(HanziFontMode.MIXED, false, random))
            assertFalse(handwrittenHanzi(HanziFontMode.PRINTED, true, random))
            assertTrue(handwrittenHanzi(HanziFontMode.HANDWRITTEN, false, random))
            assertEquals(random, handwrittenHanzi(HanziFontMode.MIXED, true, random))
        }
    }
    @Test fun absentOrUnknownSettingUsesMixedMode() {
        assertEquals(HanziFontMode.MIXED, HanziFontMode.fromStored(null))
        assertEquals(HanziFontMode.MIXED, HanziFontMode.fromStored("unknown"))
        HanziFontMode.entries.forEach { assertEquals(it, HanziFontMode.fromStored(it.name)) }
    }
}
