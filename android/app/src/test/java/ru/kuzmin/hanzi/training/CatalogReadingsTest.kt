package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.matchCatalogReadings

class CatalogReadingsTest {
    @Test fun `collapsed readings recover source-order IDs without merging history`() {
        assertEquals(listOf(1084L, 1958L), matchCatalogReadings(
            listOf("chóng", "zhòng"), listOf(1084L to "zhòng", 1958L to "zhòng"),
        ))
        assertEquals(listOf(1L, 2L), matchCatalogReadings(
            listOf("guò", "guo"), listOf(1L to "guo", 2L to "guo"),
        ))
    }
    @Test fun `correct readings retain IDs even when IDs differ from source order`() {
        assertEquals(listOf(2L, 1L), matchCatalogReadings(
            listOf("chóng", "zhòng"), listOf(1L to "zhòng", 2L to "chóng"),
        ))
    }
    @Test fun `missing sense does not steal the ID of a surviving sense`() {
        assertEquals(listOf(null, 1L), matchCatalogReadings(
            listOf("dé", "děi"), listOf(1L to "děi"),
        ))
    }
    @Test fun `new and corrected single readings are represented explicitly`() {
        assertEquals(listOf<Long?>(null), matchCatalogReadings(listOf("a"), emptyList()))
        assertEquals(listOf(1L), matchCatalogReadings(listOf("hái"), listOf(1L to "huán")))
    }
}
