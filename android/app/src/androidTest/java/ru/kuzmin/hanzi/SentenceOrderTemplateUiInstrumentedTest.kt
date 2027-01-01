package ru.kuzmin.hanzi

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.CardStatus
import android.graphics.Bitmap
import java.io.File

class SentenceOrderTemplateUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val tokenMatcher = SemanticsMatcher("sentence token") {
        it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.order.token.")
    }
    private fun tokenTags(): List<String> = rule.onAllNodes(tokenMatcher).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.TestTag] }

    @Test fun templateGrowsCreditsOnlyHiddenWordsAndNewPhrasesRequireFullAssembly() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        try {
            matchingTestDecoys(database)
            val setId = database.createSet("Sentence template UI ${System.nanoTime()}", "")
            val textWords = listOf("我", "想", "喝", "茶", "你", "好")
            val cards = textWords.map { word -> database.getTextImportCards().first { it.hanzi == word && it.isSystem } }
            cards.forEach { database.linkExistingCard(setId, it.id) }
            database.saveScheduledCards(database.getScheduledCardsByIds(cards.map { it.id }).map {
                it.copy(status = CardStatus.LEARNING, cycleCorrect = 4, nextReviewAt = 0)
            })
            val content = textWords.joinToString("")
            val phraseId = database.savePhrase(DictionaryPhrase(setId = setId, textKey = "template-ui", number = 1,
                content = "$content。", pinyin = "", translation = "", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", content, orderingTokens = textWords))), cards.map { it.id })
            assertEquals(textWords, database.getPhrases(setId).single().exerciseData.getValue(ExerciseType.SENTENCE_ORDER).orderingTokens)
            database.setApplicationLanguage(AppLanguage.RUSSIAN)
            database.saveTrainingSettings(TrainingSettings(knownHskLevel = 6, workingStackSize = 20,
                autoPronounce = false, phraseTrainingUserTextsOnly = true, phraseCorrectAnswersRequired = 3,
                matchWordsAfterPhrase = false,wordExercisesAfterMatching=false))
            fun correctAnswers(cardId: Long) = database.getCardLearningDetails(cardId).exerciseStats.sumOf { it.correct }
            val before = cards.associate { it.id to correctAnswers(it.id) }
            rule.activityRule.scenario.recreate()
            fun start(mode: String) {
                rule.onNodeWithTag("home.list").performScrollToNode(hasTestTag("dictionary.learn.$setId"))
                rule.onNodeWithTag("dictionary.learn.$setId").performClick()
                rule.onNodeWithTag(mode).performClick()
                rule.waitUntil(30_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            }
            start("learn.newPhrases")
            rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("exercise.status") and hasText("/",substring=true)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("exercise.status").assertTextContains("/", substring=true)
            rule.onNodeWithTag("training.wordCycleCounter").assertDoesNotExist()
            rule.onNodeWithTag("training.next").assertDoesNotExist()
            val headerBounds = rule.onNodeWithTag("training.header").fetchSemanticsNode().boundsInRoot
            val footerBounds = rule.onNodeWithTag("training.footer").fetchSemanticsNode().boundsInRoot
            val undoToken = tokenTags().first()
            rule.onNodeWithTag(undoToken).performScrollTo().performClick()
            rule.onNodeWithTag("training.order.undo").performClick()
            rule.onNodeWithTag(undoToken).assertIsEnabled()
            rule.onNodeWithTag("training.content").performTouchInput { swipeUp() }
            assertEquals(headerBounds, rule.onNodeWithTag("training.header").fetchSemanticsNode().boundsInRoot)
            assertEquals(footerBounds, rule.onNodeWithTag("training.footer").fetchSemanticsNode().boundsInRoot)
            assertTrue(rule.onRoot(useUnmergedTree = true).printToString(),
                rule.onAllNodes(hasTestTag("exercise.series") and hasText("0/1")).fetchSemanticsNodes().size == 1)
            val screenshot = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "sentence-order-template.png")
            screenshot.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            // Gradle removes the isolated test app after the run; retain its QA image outside it.
            val copy = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "cp ${screenshot.absolutePath} /data/local/tmp/hanzi-sentence-order-template.png")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(copy).use { it.readBytes() }
            val firstHidden = tokenTags().map { it.substringAfterLast('.').toInt() }.toSet()
            assertEquals(3, firstHidden.size)
            val fixedIndex = textWords.indices.first { it !in firstHidden }
            rule.onNodeWithTag("training.order.fixed.$fixedIndex").assertHasClickAction().performClick()
            fun submit(correct: Boolean = true) {
                val tags = tokenTags().filter { !it.substringAfterLast('.').startsWith("x") }
                    .sortedBy { it.substringAfterLast('.').toInt() }
                (if (correct) tags else tags.reversed()).forEach { rule.onNodeWithTag(it).performScrollTo().performClick() }
                rule.onNodeWithTag("training.order.check").performClick()
            }
            fun finishMatching() {
                var fields=0
                while(rule.onAllNodesWithTag("matching.screen").fetchSemanticsNodes().isNotEmpty()) {
                    fun side(prefix: String)=rule.onAllNodes(SemanticsMatcher(prefix) {
                        it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith(prefix)
                    }).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag].substringAfterLast('.').toLong() }.toSet()
                    val left=side("matching.word.")
                    val right=side("matching.translation.")
                    assertEquals(8,left.size);assertEquals(8,right.size)
                    (left intersect right).forEach { id ->
                        rule.onNodeWithTag("matching.word.$id").performClick()
                        rule.onNodeWithTag("matching.translation.$id").performClick()
                        rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
                    }
                    rule.onNodeWithTag("matching.next").performClick()
                    rule.waitForIdle()
                    assertTrue(++fields<10)
                }
            }
            fun finishSequence() {
                rule.waitUntil(20_000) {
                    rule.onAllNodes(hasTestTag("sentence.steps.option.${cards.first().id}") or
                        hasTestTag("training.order.check") or hasTestTag("home.list") or hasTestTag("matching.screen"))
                        .fetchSemanticsNodes().isNotEmpty()
                }
                if(rule.onAllNodesWithTag("sentence.steps.option.${cards.first().id}").fetchSemanticsNodes().isEmpty()) return
                cards.forEachIndexed { index,card ->
                    rule.onNodeWithTag("sentence.steps.option.${card.id}").performClick()
                    if(index<cards.lastIndex) {
                        rule.waitUntil(20_000) { rule.onAllNodesWithTag("sentence.steps.next").fetchSemanticsNodes().isNotEmpty() }
                        rule.onNodeWithTag("sentence.steps.next").performClick()
                        rule.waitUntil(20_000) { rule.onAllNodesWithTag("sentence.steps.option.${cards[index+1].id}").fetchSemanticsNodes().isNotEmpty() }
                    }
                }
                rule.waitUntil(20_000) {
                    rule.onAllNodes(hasTestTag("training.next") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                rule.onNodeWithTag("training.next").performClick()
                rule.waitUntil(20_000) {
                    rule.onAllNodes(hasTestTag("training.order.check") or hasTestTag("home.list") or hasTestTag("matching.screen"))
                        .fetchSemanticsNodes().isNotEmpty()
                }
                finishMatching()
            }
            submit()
            rule.onNodeWithTag("training.order.fixed.$fixedIndex").assertHasClickAction()
            rule.awaitExerciseSeries("0/1")
            rule.onNodeWithTag("training.next").assertIsEnabled().performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("sentence.steps.option.${cards.first().id}").fetchSemanticsNodes().isNotEmpty() }
            cards.forEachIndexed { index, card ->
                assertEquals(before.getValue(card.id) + if (index in firstHidden) 1 else 0,
                    correctAnswers(card.id))
            }
            finishSequence()
            rule.waitUntil(20_000) { tokenTags().size == 4 }
            submit()
            rule.awaitExerciseSeries("0/1")
            rule.onNodeWithTag("training.next").performClick()
            // The previous chain learned the remaining words; continue with assembly directly.
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithTag("sentence.steps.next").assertCountEquals(0)
            // The second consecutive success advances directly from four gaps to six.
            rule.waitUntil(20_000) { tokenTags().size == 6 }
            // An error reduces six gaps to four, without inflating the phrase count.
            submit(false)
            rule.awaitExerciseSeries("0/1")
            val wordCounts = cards.map { correctAnswers(it.id) }
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { tokenTags().size == 4 }
            assertEquals(wordCounts, cards.map { correctAnswers(it.id) })
            assertEquals(0, database.getSentenceOrderStreaks()[phraseId])
            // An immediate correction is practice, not another independent level success.
            submit()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { tokenTags().size==4 }
            assertEquals(0,database.getSentenceOrderStreaks()[phraseId])
            assertEquals(wordCounts,cards.map { correctAnswers(it.id) })
            for (size in 5..6) {
                assertEquals(size, tokenTags().size)
                submit()
                rule.awaitExerciseSeries("${if (size == 6) 1 else 0}/1")
                rule.onNodeWithTag("training.next").performClick()
                finishSequence()
                if (size < 6) rule.waitUntil(20_000) { tokenTags().size == size + 1 }
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("home.list").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Хорошо").performClick()
            assertTrue(phraseId in database.getFullAssemblyPhraseIds())
            database.saveTrainingSettings(database.getTrainingSettings()!!.copy(matchWordsAfterPhrase = true))
            database.saveScheduledCards(database.getScheduledCardsByIds(cards.map { it.id }).map {
                it.copy(status=CardStatus.LEARNING,cycleCorrect=4,nextReviewAt=0)
            })
            rule.activityRule.scenario.recreate()
            // All phrases still includes a finished, untranslated phrase and now has one distractor.
            start("learn.allPhrases")
            assertEquals(7, tokenTags().size)
            assertEquals(1, tokenTags().count { it.substringAfterLast('.').startsWith("x") })
            submit(false)
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.screen").fetchSemanticsNodes().isNotEmpty() }
            finishMatching()
            rule.waitUntil(20_000) { tokenTags().size == 6 }
            assertFalse(phraseId in database.getFullAssemblyPhraseIds())
            submit()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { tokenTags().size == 6 }
            rule.onNodeWithTag("matching.next").assertDoesNotExist()
            assertTrue(phraseId in database.getFullAssemblyPhraseIds())
            submit()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("home.list").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Хорошо").performClick()
            assertTrue(phraseId in database.getFullAssemblyPhraseIds())
            start("learn.allPhrases")
            assertEquals(7,tokenTags().size)
        } finally {
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }

    @Test fun ordinaryTrainingCreditsOnlyGapsAndPenalisesOnlyCurrentCardWhileOtherTypesKeepSharedCredit() {
        val database = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = database.exportProgressSnapshot()
        var fixturePhraseId: Long? = null
        try {
            val hsk = database.getSets().first { it.name == "HSK-1" }
            val textWords = listOf("我", "想", "喝", "茶", "你", "好")
            val cards = textWords.map { word -> database.getTextImportCards().first { it.hanzi == word && it.isSystem } }
            val target = cards.first()
            val content = textWords.joinToString("")
            val phraseId = database.savePhrase(DictionaryPhrase(setId = hsk.id, textKey = "000-template-main", number = 1,
                content = "$content。", pinyin = "", translation = "Проверка главной сборки", construction = "",
                exerciseTypes = setOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_GAP),
                exerciseData = mapOf(
                    ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", content, orderingTokens = textWords),
                    ExerciseType.SENTENCE_GAP to PhraseExerciseData("____想喝茶你好", "我", options = listOf("我", "他")),
                )), cards.map { it.id })
            fixturePhraseId = phraseId
            // Isolate the selected card without modifying the ordinary installed app.
            database.writableDatabase.execSQL("UPDATE card_scheduler SET status='MASTERED'")
            val initial = database.getScheduledCardsByIds(listOf(target.id)).single().copy(
                status = CardStatus.LEARNING, cycleCorrect = 2, nextReviewAt = 0,
            )
            database.saveScheduledCards(listOf(initial))
            database.writableDatabase.execSQL("INSERT OR REPLACE INTO phrase_presentations SELECT id, 100000, 0 FROM dictionary_phrases")
            database.writableDatabase.execSQL("UPDATE phrase_presentations SET presentation_count=0 WHERE phrase_id=?", arrayOf(phraseId))
            database.setApplicationLanguage(AppLanguage.RUSSIAN)
            database.saveTrainingSettings(TrainingSettings(0, 5, autoPronounce = false, matchWordsAfterPhrase = false))
            fun correct(id: Long) = database.getCardLearningDetails(id).exerciseStats.sumOf { it.correct }
            fun errors(id: Long) = database.getCardLearningDetails(id).exerciseStats.sumOf { it.errors }
            fun open(type: ExerciseType) {
                database.saveTrainingSession(TrainingSession(type, listOf(target.id), 0))
                rule.activityRule.scenario.recreate()
                rule.onNodeWithTag("home.continue").performClick()
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            }
            val before = cards.associate { it.id to correct(it.id) }
            open(ExerciseType.SENTENCE_ORDER)
            val hidden = tokenTags().map { it.substringAfterLast('.').toInt() }.sorted()
            assertEquals(3, hidden.size)
            assertTrue(0 in hidden)
            hidden.forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.check").performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { database.getPhraseLearningStreaks()[phraseId] == 1 }
            cards.forEachIndexed { index, card -> assertEquals(before.getValue(card.id) + if (index in hidden) 1 else 0, correct(card.id)) }
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            val errorsBefore = cards.associate { it.id to errors(it.id) }
            open(ExerciseType.SENTENCE_ORDER)
            val secondHidden = tokenTags().map { it.substringAfterLast('.').toInt() }.sortedDescending()
            assertEquals(4, secondHidden.size)
            secondHidden.forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
            rule.onNodeWithTag("training.order.check").performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { database.getSentenceOrderStreaks()[phraseId] == 0 }
            cards.forEach { card -> assertEquals(errorsBefore.getValue(card.id) + if (card.id == target.id) 1 else 0, errors(card.id)) }
            assertEquals(0, database.getScheduledCardsByIds(listOf(target.id)).single().cycleCorrect)
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            val beforeGap = cards.associate { it.id to correct(it.id) }
            open(ExerciseType.SENTENCE_GAP)
            rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { correct(target.id) == beforeGap.getValue(target.id) + 1 }
            cards.forEach { card -> assertEquals(beforeGap.getValue(card.id) + 1, correct(card.id)) }
        } finally {
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
            fixturePhraseId?.let(database::deletePhrase)
            database.importProgressSnapshot(baseline)
            database.close()
        }
    }
}
