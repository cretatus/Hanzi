package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test

class TrainingVocabularyCacheTest {
    @Test fun normalAnswersAndGraduationDoNotReloadWordsOrLosePhraseMemo() {
        val cache=TrainingVocabularyCache()
        val state=ScheduledCard(1,CardStatus.LEARNING,cycleCorrect=3)
        val first=cache.get(1,"ru",0,listOf(state),listOf(1)) { listOf("我","喝","茶") }
        val segmentation=first.words("我喝茶。")
        val next=cache.get(1,"ru",0,listOf(state.copy(status=CardStatus.REVIEW_WAITING,cycleCorrect=0)),emptyList()) {
            error("An ordinary answer must not requery the vocabulary")
        }
        assertSame(first,next)
        assertSame(segmentation,next.words("我喝茶。"))
    }
    @Test fun introducingANewWordRechecksPreviouslyBlockedPhrases() {
        val cache=TrainingVocabularyCache()
        val states=listOf(ScheduledCard(1,CardStatus.LEARNING),ScheduledCard(2,CardStatus.NEW))
        val first=cache.get(1,"ru",0,states,listOf(1)) { listOf("我","茶") }
        assertNull(first.words("我喝茶。"))
        val next=cache.get(1,"ru",0,states.map { it.copy(status=CardStatus.LEARNING) },listOf(1,2)) { listOf("我","喝","茶") }
        assertNotSame(first,next)
        assertEquals(listOf("我","喝","茶"),next.words("我喝茶。"))
    }
    @Test fun editsAndHskChangesReloadWhileUnchangedWordsReuseTheTrie() {
        val cache=TrainingVocabularyCache();val states=listOf(ScheduledCard(1,CardStatus.LEARNING))
        val first=cache.get(1,"ru",0,states,listOf(1)) { listOf("茶") }
        val edited=cache.get(1,"ru",1,states,listOf(1)) { listOf("水") }
        assertNotSame(first,edited)
        var reloads=0
        assertSame(edited,cache.get(2,"en",1,states,listOf(1)) { reloads++; listOf("水") })
        assertEquals(1,reloads)
    }
    @Test fun activeNewCardsAndPriorIntroductionsUseTheSameKnownWordGateAsDatabase() {
        val cache=TrainingVocabularyCache();val active=ScheduledCard(1,CardStatus.NEW)
        val first=cache.get(1,"ru",0,listOf(active),listOf(1)) { listOf("茶") }
        assertSame(first,cache.get(1,"ru",0,listOf(active.copy(totalPresentations=1)),emptyList()) { error("Still known") })
        val empty=cache.get(1,"ru",0,listOf(active),emptyList()) { emptyList() }
        assertNull(empty.words("茶"))
    }
}
