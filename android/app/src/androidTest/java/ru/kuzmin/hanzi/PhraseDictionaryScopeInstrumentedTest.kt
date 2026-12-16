package ru.kuzmin.hanzi

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.DictionaryPhrase
import ru.kuzmin.hanzi.data.HanziDatabase

class PhraseDictionaryScopeInstrumentedTest {
    @Test
    fun newPhraseThresholdDoesNotHidePractisedPhrasesFromAllMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = HanziDatabase(context)
        val setId = database.createSet("Phrase threshold ${System.nanoTime()}", "")
        try {
            val card = database.getCards(database.getSets().first { it.name == "HSK-1" }.id).first()
            database.linkExistingCard(setId, card.id)
            fun phrase(number: Int) = database.savePhrase(DictionaryPhrase(
                setId = setId, textKey = "threshold", number = number,
                content = "${card.hanzi}。$number", pinyin = "", translation = "test", construction = "",
            ), listOf(card.id))
            val unseen = phrase(1)
            val learning = phrase(2)
            val practised = phrase(3)
            repeat(2) { database.recordPhraseAnswer(learning, true) }
            repeat(3) { database.recordPhraseAnswer(practised, true) }
            val before = database.getPhraseLearningStreaks()
            fun pool(threshold: Int? = null) = database.getPhraseTrainingPhrases(
                setId, userTextsOnly = true, maxCorrectStreakExclusive = threshold,
            ).map { it.id }.toSet()
            assertEquals(setOf(unseen, learning, practised), pool())
            assertEquals(setOf(unseen, learning), pool(3))
            assertEquals(setOf(unseen), pool(2))
            assertEquals(before, database.getPhraseLearningStreaks())
            database.recordPhraseAnswer(practised, false)
            assertEquals(setOf(unseen, learning, practised), pool(3))

            // Re-run the non-destructive 39 -> 40 migration in the isolated test app.
            val sql = database.writableDatabase
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val bundledBefore = database.getPhrases(hsk.id)
            val bundledPhrase = bundledBefore.first().id
            database.recordPhraseAnswer(bundledPhrase, true)
            val streaksBeforeMigration = database.getPhraseLearningStreaks()
            sql.execSQL("DROP INDEX IF EXISTS idx_phrase_cards_card_phrase")
            database.onUpgrade(sql, 39, 40)
            assertEquals(bundledBefore, database.getPhrases(hsk.id))
            assertEquals(streaksBeforeMigration, database.getPhraseLearningStreaks())
            val plan = sql.rawQuery(
                "EXPLAIN QUERY PLAN SELECT phrase_id FROM dictionary_phrase_cards WHERE card_id = ?",
                arrayOf(card.id.toString()),
            ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(3)) } }
            assertTrue(plan.any { "idx_phrase_cards_card_phrase" in it })
            assertEquals(setOf(unseen, learning, practised), pool())
            assertEquals(2, database.getPhraseLearningStreaks()[learning])
        } finally {
            database.deleteSet(setId)
            database.close()
        }
    }

    @Test
    fun sharedWordDoesNotExposeUserPhrasesFromAnotherDictionary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Instrumentation targets the separate .uitest app, never the user's database.
        val database = HanziDatabase(context)
        val suffix = System.nanoTime()
        val firstSet = database.createSet("Scope A $suffix", "")
        val secondSet = database.createSet("Scope B $suffix", "")
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            assertTrue(database.getPhraseTrainingCards(hsk.id).isNotEmpty())
            assertTrue(database.getPhraseTrainingCards(hsk.id, userTextsOnly = true).isEmpty())
            val bundledPhrase = database.getPhrases(hsk.id).first { it.linkedCardIds.isNotEmpty() }
            val sharedCardId = bundledPhrase.linkedCardIds.first()
            database.linkExistingCard(firstSet, sharedCardId)
            database.linkExistingCard(secondSet, sharedCardId)
            fun addPhrase(setId: Long) = database.savePhrase(
                DictionaryPhrase(
                    setId = setId, textKey = "scope-$suffix", number = 1,
                    content = "你好。", pinyin = "nǐ hǎo", translation = "Здравствуйте.", construction = "",
                ),
                listOf(sharedCardId),
            )
            val firstPhrase = addPhrase(firstSet)
            val secondPhrase = addPhrase(secondSet)
            val corpus = database.getAllPhrases()
            val systemSets = database.getSets().filter { it.isReadOnly }.map { it.id }.toSet()
            // Compare SQL selection against the old in-memory filtering rules.
            for (owner in listOf(null, hsk.id, firstSet, secondSet)) {
                for (userOnly in listOf(false, true)) {
                    val expected = corpus.filter {
                        if (it.setId in systemSets) !userOnly else owner != null && it.setId == owner
                    }
                    assertEquals(expected.map { it.id }, database.getContextTrainingPhrases(owner, userTextsOnly = userOnly).map { it.id })
                    if (owner != null) {
                        val setCards = database.getSetCardIds(owner)
                        assertEquals(expected.filter { p -> p.linkedCardIds.any { it in setCards } }.map { it.id },
                            database.getPhraseTrainingPhrases(owner, userTextsOnly = userOnly).map { it.id })
                    }
                }
            }

            val mainPool = database.getContextTrainingPhrases(null).map { it.id }.toSet()
            assertTrue(bundledPhrase.id in mainPool)
            assertFalse(firstPhrase in mainPool || secondPhrase in mainPool)

            for ((owner, ownPhrase, foreignPhrase) in listOf(
                Triple(firstSet, firstPhrase, secondPhrase),
                Triple(secondSet, secondPhrase, firstPhrase),
            )) {
                val wordPool = database.getContextTrainingPhrases(owner).map { it.id }.toSet()
                assertTrue(ownPhrase in wordPool && bundledPhrase.id in wordPool)
                assertFalse(foreignPhrase in wordPool)
                val phrasePool = database.getPhraseTrainingPhrases(owner).map { it.id }.toSet()
                assertTrue(ownPhrase in phrasePool && bundledPhrase.id in phrasePool)
                assertFalse(foreignPhrase in phrasePool)
                val userOnlyPool = database.getPhraseTrainingPhrases(owner, userTextsOnly = true)
                assertTrue(userOnlyPool.map { it.id }.toSet() == setOf(ownPhrase))
            }
        } finally {
            database.deleteSet(firstSet)
            database.deleteSet(secondSet)
            database.close()
        }
    }
}
