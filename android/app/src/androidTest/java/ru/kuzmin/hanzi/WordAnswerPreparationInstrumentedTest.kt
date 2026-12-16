package ru.kuzmin.hanzi

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import kotlin.random.Random
import kotlin.system.measureNanoTime

/** Measures only answer preparation on a bundled dictionary, without importing phone data. */
class WordAnswerPreparationInstrumentedTest {
    @Test fun largeDictionarySelectionKeepsConstraintsWithoutFullExpensiveScans() {
        val db=HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val set=db.getSets().single { it.name=="Общий китайский" }
            var cards=emptyList<HanziCard>()
            val readTime=measureNanoTime { cards=db.getCards(set.id) }
            assertTrue(cards.size>=8000)
            val correct=cards.first { it.hanzi.count { c -> c in '\u3400'..'\u9fff' }==3 && it.translation.length>15 }
            for(type in listOf(ExerciseType.HANZI_TO_TRANSLATION,ExerciseType.TRANSLATION_TO_HANZI)) {
                val answer: (HanziCard)->String=if(type==ExerciseType.HANZI_TO_TRANSLATION) ({ it.translation }) else ({ it.hanzi })
                val legacy=legacySelection(correct,cards,type,answer)
                selectWordAnswerCards(correct,type,answer,emptyList(),cards,cards,{ emptyList() },random=Random(72))
                var legacyCalls=0;var newCalls=0
                val oldTime=measureNanoTime { legacySelection(correct,cards,type) { legacyCalls++;answer(it) } }
                var selected=emptyList<HanziCard>()
                val newTime=measureNanoTime { selected=selectWordAnswerCards(correct,type,{ newCalls++;answer(it) },
                    emptyList(),cards,cards,{ emptyList() },random=Random(72)) }
                assertEquals(4,legacy.size);assertEquals(4,selected.size)
                assertEquals(4,selected.map(answer).distinct().size)
                assertTrue(selected.none { it.id==correct.id || matchingGlossesOverlap(it.translation,correct.translation) })
                if(type==ExerciseType.TRANSLATION_TO_HANZI) assertTrue(selected.all { it.hanzi.count { c -> c in '\u3400'..'\u9fff' }==3 })
                assertTrue("Avoid full-pool label evaluation: $newCalls vs $legacyCalls",newCalls*20<legacyCalls)
                Log.i("WordAnswerPreparation","rows=${cards.size}, type=$type, readMs=${readTime/1_000_000}, oldMs=${oldTime/1_000_000}, newMs=${newTime/1_000_000}, labels=$legacyCalls->$newCalls")
            }
        } finally { db.close() }
    }

    /** Previous full-filter / distinct / shuffle algorithm kept solely as a benchmark baseline. */
    private fun legacySelection(correct: HanziCard,pool: List<HanziCard>,type: ExerciseType,answer: (HanziCard)->String): List<HanziCard> {
        val result=mutableListOf<HanziCard>();val labels=mutableSetOf(answer(correct));val random=Random(72)
        val written=type==ExerciseType.TRANSLATION_TO_HANZI
        val length=correct.hanzi.count { it in '\u3400'..'\u9fff' }
        fun take(count: Int) {
            if(count<=0) return
            pool.asSequence().filter {
                it.id!=correct.id && cardHanziKey(it.hanzi) !in emptySet<String>() &&
                    (!written || it.hanzi.count { c -> c in '\u3400'..'\u9fff' }==length) &&
                    !matchingGlossesOverlap(correct.translation,it.translation) &&
                    answer(it).isNotBlank() && answer(it) !in labels
            }.distinctBy(answer).toList().shuffled(random).take(count).forEach { result+=it;labels+=answer(it) }
        }
        take(2);take(4-result.size)
        return result
    }
}
