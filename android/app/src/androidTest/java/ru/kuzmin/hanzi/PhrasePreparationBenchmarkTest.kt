package ru.kuzmin.hanzi

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.training.PhraseVocabulary
import kotlin.system.measureNanoTime

/** Device benchmark; timings are informational, equality of selected cards is required. */
class PhrasePreparationBenchmarkTest {
    @Test fun optimizedPreparationPreservesSelectionOnBundledCorpus() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val sets = database.getSets()
            val setId = sets.first { it.name == "HSK-1" }.id
            val systemSets = sets.filter { it.isReadOnly }.map { it.id }.toSet()
            val setCards = database.getSetCardIds(setId)
            val known = database.getKnownPhraseCards(7, emptySet())
            Log.i("PhrasePreparationBenchmark", "setCards=${setCards.size}, known=${known.size}, pool=${database.getPhraseTrainingPhrases(setId).size}, candidates=${database.getPhraseTrainingCards(setId).size}")
            val suffix = Regex("\\d+$")
            fun legacyWords(content: String): List<String>? {
                val text = content.filter { it in '\u3400'..'\u9fff' }
                if (text.isEmpty()) return null
                val words = known.map { it.hanzi.trim().replace(suffix, "") }
                    .filter(String::isNotBlank).distinct().sortedByDescending(String::length)
                val result = mutableListOf<String>()
                var offset = 0
                while (offset < text.length) {
                    val word = words.firstOrNull { text.startsWith(it, offset) } ?: return null
                    result += word
                    offset += word.length
                }
                return result
            }
            var baseline = emptySet<Long>()
            val oldTime = measureNanoTime {
                val pool = database.getAllPhrases().filter { p ->
                    (p.setId in systemSets || p.setId == setId) && p.linkedCardIds.any { it in setCards }
                }
                baseline = database.getPhraseTrainingCards(setId).filter { card ->
                    pool.filter { p -> card.id in p.linkedCardIds && p.content.contains(card.hanzi.trim().replace(suffix, "")) }
                        .any { legacyWords(it.content).orEmpty().size >= 2 }
                }.map { it.id }.toSet()
            }
            var optimized = emptySet<Long>()
            val newTime = measureNanoTime {
                val pool = database.getPhraseTrainingPhrases(setId)
                val vocabulary = PhraseVocabulary(known.map { it.hanzi })
                val cards = database.getPhraseTrainingCards(setId).associateBy { it.id }
                val selected = mutableSetOf<Long>()
                pool.forEach { phrase ->
                    if (vocabulary.words(phrase.content).orEmpty().size >= 2) {
                        phrase.linkedCardIds.forEach { id ->
                            val card = cards[id]
                            if (card != null && phrase.content.contains(card.hanzi.trim().replace(suffix, ""))) selected += id
                        }
                    }
                }
                optimized = selected
                // Repeated UI checks reuse cached segmentation results.
                pool.forEach { vocabulary.words(it.content) }
            }
            assertEquals(baseline, optimized)
            assertTrue("Benchmark must exercise a non-empty phrase selection", optimized.isNotEmpty())
            Log.i("PhrasePreparationBenchmark", "HSK-1 cards=${optimized.size}, oldMs=${oldTime / 1_000_000}, newMs=${newTime / 1_000_000}")
        } finally {
            database.close()
        }
    }
}
