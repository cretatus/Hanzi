package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class SentenceTranslationUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun boardIds(): List<Long> = rule.onAllNodes(SemanticsMatcher("matching words") {
        it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("matching.word.")
    }).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag].substringAfterLast('.').toLong() }

    @Test fun translationCreditsAllWordsAndWrongAnswerMatchesThenResumesTheSamePhrase() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "translation-ui-${System.nanoTime()}").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val clock = MutableTrainingClock(now)
        val context = object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        var db = HanziDatabase(context, clock)
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            matchingTestDecoys(db)
            val set = db.createSet("Translation fixture", "")
            // Put this isolated fixture in the built-in phrase scope so a saved
            // global session deterministically starts the new exercise.
            db.writableDatabase.execSQL("UPDATE card_sets SET is_read_only=1 WHERE id=?", arrayOf(set))
            val words = (0 until 8).map { (0x9F90 + it).toChar().toString().repeat(2) }
            val ids = words.mapIndexed { i, word -> db.addCard(set, word, "test$i", "значение$i", "") }
            db.saveScheduledCards(ids.mapIndexed { i, id -> ScheduledCard(id,
                if (i == 2) CardStatus.REVIEW_WAITING else CardStatus.LEARNING,
                cycleCorrect = if (i == 2) 0 else 2, globalCorrectStreak = 4,
                reviewIntervalMillis = 200_000, nextReviewAt = if (i == 2) now + 200_000 else 0) })
            // Only phrases with 5–10 Russian words are eligible for translation.
            val translation = "Сегодня я решил прочитать эту новую интересную книгу."
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "translation", number = 1,
                content = words.take(3).joinToString("") + "。", pinyin = "", translation = translation, construction = ""), ids.take(3))
            db.savePhrase(DictionaryPhrase(setId = set, textKey = "donor", number = 1,
                content = "另一个例子。", pinyin = "", translation = "Совсем другие отвлекающие слова.", construction = ""), emptyList())
            db.recordSentenceOrderAnswer(phrase, true, true, 3, 2)
            val chineseLevel = db.getSentenceOrderLevels().getValue(phrase)
            val wordCount = translationWords(translation).size
            val originalCards = db.getCardsByIds(ids.take(3)).associateBy { it.id }
            fun mount() {
                val cards = db.getCards(set)
                val schedules = db.getScheduledTrainingCards(7, set)
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
                    Surface(Modifier.fillMaxSize().padding(padding)) {
                        Training(cards, schedules, 7, set, null, null, LocalTrainingMode.WORDS,
                            false, emptyList(), PhraseVocabulary(), SchedulerConfig(), 3, false, "ru", db,
                            clock, {}, {}, matchWordsAfterPhrase = false, wordExercisesAfterMatching = false)
                    }
                } } } }
            }
            fun waitForTranslation() {
                try {
                    rule.waitUntil(30_000) { rule.onAllNodesWithText("Соберите перевод в исходном порядке.").fetchSemanticsNodes().isNotEmpty() }
                } catch (error: Throwable) {
                    throw AssertionError("session=${db.getTrainingSession()} states=${db.getScheduledCardsByIds(ids)}\n" +
                        rule.onRoot().printToString(), error)
                }
                rule.onNodeWithTag("training.question").assertTextEquals(words.take(3).joinToString("") + "。")
            }
            fun submit(correct: Boolean) {
                val indices = (0 until wordCount).toList().let { if (correct) it else it.reversed() }
                indices.forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
                rule.onNodeWithTag("training.order.check").performClick()
                rule.onNodeWithTag("training.result").assertIsDisplayed()
                rule.onNodeWithTag("training.next").assertIsDisplayed().assertIsEnabled()
            }
            db.saveTrainingSession(TrainingSession(ExerciseType.SENTENCE_TRANSLATION, listOf(ids[0]), 0))
            mount()
            waitForTranslation()
            repeat(5) { rule.onNodeWithTag("training.order.token.${wordCount + it}").assertExists() }
            rule.onNodeWithText(translation).assertDoesNotExist()
            submit(true)
            val resultBounds = rule.onNodeWithTag("training.result").fetchSemanticsNode().boundsInRoot
            rule.onNodeWithTag("training.content").performTouchInput { swipeDown() }
            assertEquals(resultBounds, rule.onNodeWithTag("training.result").fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getSentenceTranslationSuccessTimes()[phraseContentKey(words.take(3).joinToString("") + "。")] == now }
            // A committed success precedes asynchronous preparation of the next
            // question. Wait for the UI advance before replacing its session.
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.next").fetchSemanticsNodes().isEmpty() }
            ids.take(3).forEach { id -> assertEquals(originalCards.getValue(id).correctAnswers + 1, db.getCardsByIds(listOf(id)).single().correctAnswers) }
            assertTrue(boardIds().isEmpty())
            assertEquals(now + 200_000, db.getScheduledCardsByIds(listOf(ids[2])).single().nextReviewAt)
            clear()
            assertEquals(now, db.getSentenceTranslationSuccessTimes().getValue(phraseContentKey(words.take(3).joinToString("") + "。")))
            db.close()
            db = HanziDatabase(context, clock)
            db.saveTrainingSession(TrainingSession(ExerciseType.SENTENCE_TRANSLATION, listOf(ids[0]), 0))
            mount()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.question").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Соберите перевод в исходном порядке.").assertDoesNotExist()
            clear()
            clock.advanceBy(TRANSLATION_REPEAT_DELAY_MILLIS)
            db.saveTrainingSession(TrainingSession(ExerciseType.SENTENCE_TRANSLATION, listOf(ids[0]), 0))
            mount()
            waitForTranslation()
            repeat(5) { rule.onNodeWithTag("training.order.token.${wordCount + it}").assertExists() }
            val beforeError = db.getScheduledCardsByIds(ids).associateBy { it.cardId }
            submit(false)
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { boardIds().size == WORD_MATCHING_PAIR_COUNT }
            assertEquals(ExerciseType.SENTENCE_TRANSLATION,db.getTrainingSession()!!.exerciseType)
            assertEquals(phrase,db.getTrainingSession()!!.sentenceRetryPhraseId)
            assertEquals(beforeError, db.getScheduledCardsByIds(ids).associateBy { it.cardId })
            assertEquals(now, db.getSentenceTranslationSuccessTimes().getValue(phraseContentKey(words.take(3).joinToString("") + "。")))
            val shown = checkNotNull(db.getTrainingSession()?.matchingBoard).wordOrder
            assertEquals(matchingTargetPairCount(2),shown.size)
            assertTrue(shown.containsAll(ids.take(3)))
            shown.take(3).forEach { id ->
                rule.onNodeWithTag("matching.word.$id").performClick()
                rule.onNodeWithTag("matching.translation.$id").performClick()
            }
            clear()
            mount() // Preserve the partially completed matching field and translation retry.
            rule.waitUntil(20_000) { boardIds().size == WORD_MATCHING_PAIR_COUNT }
            assertEquals(ExerciseType.SENTENCE_TRANSLATION,db.getTrainingSession()!!.exerciseType)
            assertEquals(phrase,db.getTrainingSession()!!.sentenceRetryPhraseId)
            assertEquals(shown.toSet(),db.getTrainingSession()!!.matchingBoard!!.wordOrder.toSet())
            shown.drop(3).forEach { id ->
                rule.onNodeWithTag("matching.word.$id").performClick()
                rule.onNodeWithTag("matching.translation.$id").performClick()
            }
            rule.onNodeWithTag("matching.next").performClick()
            waitForTranslation()
            repeat(5) { rule.onNodeWithTag("training.order.token.${wordCount + it}").assertExists() }
            val beforeRetry = db.getCardsByIds(ids.take(3)).associateBy { it.id }
            submit(true)
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getSentenceTranslationSuccessTimes()[phraseContentKey(words.take(3).joinToString("") + "。")] == clock.nowMillis() }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.next").fetchSemanticsNodes().isEmpty() }
            ids.take(3).forEach { id -> assertEquals(beforeRetry.getValue(id).correctAnswers + 1, db.getCardsByIds(listOf(id)).single().correctAnswers) }
            assertTrue(boardIds().isEmpty())
            assertEquals(chineseLevel, db.getSentenceOrderLevels().getValue(phrase))
            assertTrue(phrase in db.getFullAssemblyPhraseIds())
        } finally { clear(); db.close(); directory.deleteRecursively() }
    }
}
