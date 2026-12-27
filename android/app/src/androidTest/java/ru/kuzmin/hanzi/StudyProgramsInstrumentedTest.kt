package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import java.io.File

class StudyProgramsInstrumentedTest {
    @Test fun mixedRepairsRestartFreshKeepTimersOwnershipAndOrdinarySession() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=File(context.cacheDir,"study-${System.nanoTime()}").apply { mkdirs() }
        val wrapped=object:ContextWrapper(context) { override fun getDatabasePath(name:String)=File(directory,name) }
        val db=HanziDatabase(wrapped)
        try {
            matchingTestDecoys(db)
            val setId=db.createSet("Проработка фикстура","")
            val words=listOf("甲乙","甲丙","甲丁","乙丙","丙丁","丁戊","戊己","己庚","庚辛","辛壬")
            val readings=listOf("jiǎyǐ","jiǎbǐng","jiǎdīng","yǐbǐng","bǐngdīng","dīngwù","wùjǐ","jǐgēng","gēngxīn","xīnrén")
            val ids=words.mapIndexed { i,w -> db.addCard(setId,w,readings[i],"значение$i","") }
            db.saveScheduledCards(ids.map { ScheduledCard(it,CardStatus.LEARNING,reviewIntervalMillis=8*86400000L) })
            val trapSet=db.createSet("Слово с неоднозначным разбиением","")
            val trap=db.addCard(trapSet,"甲乙甲","jiǎyǐjiǎ","помеха разбиению","")
            db.saveScheduledCards(listOf(ScheduledCard(trap,CardStatus.LEARNING)))
            db.recordAnswer(ids[0],false,exerciseType=ExerciseType.TRANSLATION_TO_HANZI.name)
            db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION,listOf(ids.last()),2))
            val ordinary=db.getTrainingSession()
            val set=db.getSets().single { it.id==setId }
            val settings=TrainingSettings(0,20,autoPronounce=false,minReviewIntervalMillis=86400000L)
            val phraseId=db.savePhrase(DictionaryPhrase(setId=setId,textKey="study-fixture",number=1,content="甲乙甲丙。",pinyin="jiǎ yǐ jiǎ bǐng",
                translation="Первое и второе.",construction="[grammar:test]",exerciseTypes=setOf(ExerciseType.SENTENCE_ORDER),
                exerciseData=mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("Первое и второе.","甲乙甲丙",orderingTokens=words.take(2)))),ids.take(2))
            val first=StudyController(db,context,set,settings,"repair",emptyList())
            val question=checkNotNull(first.question(false))
            val distractor=question.optionCards.entries.first { it.value.id!=question.card.id }
            first.selectedLabel=distractor.key
            first.commit(false)
            assertEquals(listOf(ids[0],distractor.value.id),first.session.program.repairs.map { it.cardId })
            val restored=StudyController(db,context,set,settings,"repair",emptyList())
            assertTrue("A new launch must not resume local repairs",restored.session.program.repairs.isEmpty())
            repeat(8) { db.recordAnswer(ids.last(),false,exerciseType=ExerciseType.HANZI_TO_TRANSLATION.name) }
            val fresh=StudyController(db,context,set,settings,"repair",emptyList())
            assertEquals(ids.last(),fresh.session.program.roots.first())
            val failed=checkNotNull(first.question(false))
            val beforeRepair=db.getScheduledCardsByIds(listOf(failed.card.id)).single()
            first.selectedLabel=failed.options.first { it!=failed.correctAnswer }
            first.commit(false)
            assertTrue(first.session.program.repairs.single { it.cardId==failed.card.id }.hadErrors)
            var steps=0
            val targets=setOf(ids[0],failed.card.id)
            val drawn=mutableMapOf<Long,MutableSet<String>>()
            var unrelatedChecked=false
            while(steps++<120) {
                val q=first.question(false)
                if(targets.all { it in first.session.program.resolved && first.session.program.repairs.none { r -> r.cardId==it } }) break
                if(q!=null) {
                    q.writingHanzi?.let { drawn.getOrPut(q.card.id) { mutableSetOf() }.add(it) }
                    first.commit(true)
                } else {
                    var b=checkNotNull(first.session.board)
                    if(!unrelatedChecked && first.session.program.repairs.isNotEmpty()) {
                        val anchor=first.session.program.repairs.first()
                        val other=b.wordOrder.filter { it!=anchor.cardId && it !in b.matched }.take(2)
                        if(other.size==2) {
                            first.pair(other[0],other[1],b,first.boardPinyin())
                            assertEquals(anchor,first.session.program.repairs.single { it.cardId==anchor.cardId })
                            assertTrue(first.session.program.repairs.map { it.cardId }.containsAll(other))
                            unrelatedChecked=true
                        }
                    }
                    for(id in b.wordOrder.toList()) if(id !in b.matched) { b=b.answer(id,id); first.pair(id,id,b,first.boardPinyin()) }
                    first.nextBoard()
                }
            }
            assertTrue("Repair must finish",steps<120)
            assertTrue("Unrelated pair mistake must preserve the anchor",unrelatedChecked)
            val repairedState=db.getScheduledCardsByIds(listOf(failed.card.id)).single()
            assertEquals((beforeRepair.reviewIntervalMillis / (1L shl (repairedState.totalErrors-beforeRepair.totalErrors).coerceIn(0,30))).coerceAtLeast(86400000L),
                repairedState.reviewIntervalMillis)
            val writable=loadWritingCharacters(context).map { it.hanzi }.toSet()
            assertEquals(words[0].map(Char::toString).filter { it in writable }.toSet(),drawn[ids[0]].orEmpty())
            assertEquals(ordinary,db.getTrainingSession())
            assertTrue("Repair must use the linked phrase",db.getSentenceOrderLevels().containsKey(phraseId))
            val extra=db.getSets().single { it.name=="Extra" }
            assertTrue(db.getBrowseCards(extra.id).map { it.id }.containsAll(ids))
            assertEquals(ids.toSet(),db.getSetCardIds(setId))
            assertTrue(db.getCards(extra.id).none { it.id in ids })
            val parsed=checkNotNull(parseStudySession(first.session.json()))
            assertEquals(first.session,parsed)
            val mapped=parsed.remap({ it+1000 },{ it+2000 })
            assertEquals(parsed.program.roots.map { it+1000 },mapped.program.roots)
            val phrase=db.getPhrases(setId).single { it.id==phraseId }
            db.saveStudyGrammar(phrase,setOf("ba"))
            assertEquals(setOf("ba"),grammarTags(db.applyStudyGrammar(listOf(phrase.copy(id=phraseId+1000,
                construction="Обновлённое описание"))).single().construction))
            db.saveStudyGrammar(phrase,emptySet())
            assertTrue(grammarTags(db.applyStudyGrammar(listOf(phrase)).single().construction).isEmpty())
            assertEquals("亻",ComponentData.load(context)["休"]?.radical)
        } finally { db.close(); directory.deleteRecursively() }
    }
}
