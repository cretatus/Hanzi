package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

class PhraseUnlockInstrumentedTest {
    @Test fun localPriorityUsesOnlyOwnPhrasesAndReadsWithoutChangingProgress() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val own = db.createSet("Unlock own ${System.nanoTime()}", "")
            val foreign = db.createSet("Unlock foreign ${System.nanoTime()}", "")
            val known = db.addCard(own, "甲甲", "jiǎ", "known", "")
            val later = db.addCard(own, "丙丙", "bǐng", "later", "")
            val first = db.addCard(own, "乙乙", "yǐ", "first", "")
            val clone = db.addCard(own, "乙乙", "YI", "clone", "")
            val sharedNew = db.addCard(foreign, "丁丁", "dīng", "foreign", "")
            db.saveScheduledCards(db.getScheduledCardsByIds(listOf(known)).map { it.copy(status = CardStatus.LEARNING) })
            fun phrase(set: Long, number: Int, content: String, ids: List<Long>) = db.savePhrase(DictionaryPhrase(
                setId = set, textKey = "story", number = number, content = content, pinyin = "", translation = "", construction = "",
            ), ids)
            phrase(foreign, 0, "甲甲丙丙", listOf(known, later))
            phrase(own, 1, "甲甲乙乙", listOf(known, first, clone))
            phrase(own, 2, "“甲甲乙乙。”", listOf(known, first))
            phrase(own, 3, "甲甲丁丁", listOf(known, sharedNew)) // Not in the local dictionary: skip.
            phrase(own, 4, "甲甲丙丙", listOf(known, later))
            fun snapshot() = JSONObject(db.exportProgressSnapshot()).apply { remove("exported_at") }.toString()
            val before = snapshot()
            val states = db.getLocalScheduledTrainingCards(own)
            val priorities = db.getLocalPhraseNewCardPriorities(own, 1, states, emptySet())
            assertEquals(listOf(first, later), priorities.keys.toList())
            assertEquals(before, snapshot())
            val scheduler = CardScheduler(SchedulerConfig(workingStackSize = 2, studyShare = 1.0))
            val stack = scheduler.buildLocalWorkingStack(states, db.getSetCardIds(own), System.currentTimeMillis(), newCardPriority = priorities)
            assertEquals(listOf(known, first), stack.map { it.cardId })
            db.saveScheduledCards(stack)
            assertTrue(db.getPhraseUnlockPlanner(own, 1).inspect(db.getPhrases(own).first()).words.none { it.state == PhraseWordState.BLOCKING })
            val hsk = db.getSets().first { it.name == "HSK-1" }
            assertTrue(db.getLocalPhraseNewCardPriorities(hsk.id, 1, db.getScheduledCards(hsk.id), emptySet()).isEmpty())
        } finally { db.importProgressSnapshot(baseline); db.close() }
    }
}
