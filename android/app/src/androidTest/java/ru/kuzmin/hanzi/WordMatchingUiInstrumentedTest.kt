package ru.kuzmin.hanzi

import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

@Composable
private fun MatchingTestScreen(content: @Composable () -> Unit) {
    HanziTheme { Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) { content() } } }
}

class WordMatchingUiInstrumentedTest {
    @Test fun completedBoardCardButtonOpensInfoInsteadOfSelecting() {
        val words = listOf("我", "你", "他", "好", "喝", "茶", "水", "猫")
        val cards = words.mapIndexed { i, hanzi -> HanziCard(i + 1L, hanzi, "pin$i", "перевод$i") }
        val ids = cards.map { it.id }
        val board = mutableStateOf(WordMatchingBoard(ids, ids))
        var infoId by mutableStateOf<Long?>(null)
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards, null, board.value, false, {}, {}, {}, {},
                onPair = { _, _, after -> board.value = after; true }, onNext = {}, onUnavailable = {},
                onCardInfo = { infoId = it.id })
            infoId?.let { id ->
                val minutes = if (id == 3L) 20 * 1440 + 3 * 60 + 54 else 5 * 60 + 12
                CardInfoDialog(cards.first { it.id == id },
                    CardLearningDetails(ScheduledCard(id, CardStatus.REVIEW_WAITING), minutes * 60_000L, emptyList()),
                    safeForExercise = true, showCardContent = true, dismiss = { infoId = null })
            }
        } } }
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.runOnIdle { assertNull(infoId) }
        rule.onNodeWithTag("matching.word.1").performClick()
        for (id in ids) {
            rule.onNodeWithTag("matching.word.$id").performClick()
            rule.onNodeWithTag("matching.translation.$id").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
        }
        rule.onNodeWithTag("matching.next").assertIsEnabled()
        rule.onNodeWithTag("matching.word.3").performClick()
        rule.runOnIdle { assertEquals(3L, infoId) }
        fun dialogText(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(isDialog()))
        dialogText("他").assertIsDisplayed()
        dialogText("pin2").assertIsDisplayed()
        dialogText("перевод2").assertIsDisplayed()
        dialogText("До повторения: 20 дней 3:54").assertIsDisplayed()
        dialogText("Закрыть").performClick()
        rule.onNodeWithTag("matching.word.8").performClick()
        rule.runOnIdle { assertEquals(8L, infoId) }
        dialogText("До повторения: 5:12").assertIsDisplayed()
    }
    @Test fun completedDecoysRevealLeftWordAndAiKeepsBothOriginalColumns() {
        val cards = listOf(HanziCard(1,"猫","māo","кот"), HanziCard(2,"狗","gǒu","собака"),
            HanziCard(3,"牛","niú","корова"), HanziCard(4,"马","mǎ","лошадь"))
        val board = mutableStateOf(WordMatchingBoard(listOf(1,2),listOf(2,1),
            leftLayout=listOf(1,3,2), rightLayout=listOf(4,2,1)))
        val pinyin = mutableStateOf(false)
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards,null,board.value,false,{}, {}, {}, {},
                { _,_,after -> board.value=after; true }, {}, {}, pinyinMode=pinyin.value)
        } } }
        rule.onNodeWithTag("matching.translation.4").assertTextContains("лошадь")
        for (id in 1L..2L) {
            rule.onNodeWithTag("matching.word.$id").performClick()
            rule.onNodeWithTag("matching.translation.$id").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
        }
        rule.onNodeWithTag("matching.translation.4").assertTextContains("корова")
        rule.onNodeWithTag("training.ai").performClick()
        rule.onNodeWithTag("training.ai.check").performClick()
        val clipboard = rule.activity.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip!!.getItemAt(0).text.toString()
        cards.forEach { assertTrue(clipboard.contains("\"${it.hanzi}\";\"${it.pinyin}\";\"${it.translation}\"")) }
        rule.runOnIdle { pinyin.value=true }
        rule.onNodeWithTag("matching.translation.4").assertTextContains("niú")
        rule.onNodeWithTag("matching.translation.4").assertTextContains("корова")
    }

    @Test fun balanceUpdatesForEachPairWithoutRevealingTheRightAnswer() {
        val words = listOf("我", "你", "他", "好", "喝", "茶", "水", "猫")
        val cards = words.mapIndexed { i, hanzi -> HanziCard(i + 1L, hanzi, "pin$i", "перевод$i") }
        val ids = cards.map { it.id }
        val board = mutableStateOf(WordMatchingBoard(ids, ids))
        val counts = mutableStateMapOf<Long, Int>().apply { ids.forEach { put(it, 0) }; put(1, 3); put(2, 2) }
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards, null, board.value, false, {}, {}, {}, {},
                onPair = { left, right, after ->
                    if (left != right) { counts[left] = (counts.getValue(left)-1).coerceAtLeast(0); counts[right] = (counts.getValue(right)-1).coerceAtLeast(0) }
                    board.value = after
                    true
                }, onNext = {}, onUnavailable = {}, correctCounts = counts.toMap())
        } } }
        rule.onNodeWithTag("exercise.status").assertTextContains("+0", substring = true)
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.onNodeWithTag("matching.translation.2").performClick()
        rule.waitUntil(20_000) { board.value.balance == -2 }
        rule.onNodeWithTag("exercise.status").assertTextContains("-2", substring = true)
        rule.onNodeWithTag("matching.count.1",useUnmergedTree=true).assertTextEquals("2")
        rule.onNodeWithTag("matching.count.2",useUnmergedTree=true).assertTextEquals("1")
        rule.onNodeWithTag("exercise.status").performClick()
        val details = rule.onNodeWithTag("exercise.progress.details").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
        assertTrue(details.contains("我 — перевод1"))
        assertFalse(details.contains("你"))
        rule.onNodeWithText("Закрыть").performClick()
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.onNodeWithTag("matching.translation.1").performClick()
        rule.waitUntil(20_000) { board.value.balance == -1 }
        rule.onNodeWithTag("exercise.status").assertTextContains("-1", substring = true)
    }

    @Test fun delayedPairSaveShowsFeedbackWithoutBlockingAndFailureRollsBack() {
        val cards = listOf("我", "你", "他", "好", "喝", "茶", "水", "猫").mapIndexed { i, hanzi ->
            HanziCard(i + 1L, hanzi, "pinyin$i", "перевод$i")
        }
        val ids = cards.map { it.id }
        val board = mutableStateOf(WordMatchingBoard(ids, ids))
        val sound = mutableStateOf(true)
        var gate = CompletableDeferred<Boolean>()
        var accepted = 0
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards, null, board.value, sound.value, { sound.value = !sound.value }, {}, {}, {},
                onPair = { _, _, after ->
                    gate.await().also { if (it) { accepted++; board.value = after } }
                }, onNext = {}, onUnavailable = {}, correctCounts = mapOf(1L to 4))
        } } }
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.onNodeWithTag("matching.translation.1").performClick()
        rule.onNodeWithTag("matching.saving").assertExists()
        rule.onNodeWithTag("matching.pinyin.1", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).assertTextEquals("5")
        rule.onNodeWithTag("matching.word.2").assertIsNotEnabled()
        rule.onNodeWithTag("matching.next").assertIsNotEnabled()
        rule.onNodeWithTag("matching.sound").performClick()
        rule.runOnIdle { assertFalse(sound.value); gate.complete(false) }
        rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("matching.pinyin.1", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).assertTextEquals("4")
        rule.onNodeWithTag("matching.word.2").assertIsEnabled()
        rule.runOnIdle { gate = CompletableDeferred() }
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.onNodeWithTag("matching.translation.1").performClick()
        rule.runOnIdle { gate.complete(true) }
        rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
        rule.runOnIdle { assertEquals(1, accepted); assertEquals(setOf(1L), board.value.matched) }
        rule.onNodeWithTag("matching.pinyin.1", useUnmergedTree = true).assertExists()
    }

    @Test fun pinyinPairsRevealOneMeaningAndAiContainsAnswersWithoutWordOnlyActions() {
        val cards = listOf("我", "你", "他", "好", "喝", "茶", "水", "人").mapIndexed { i, word ->
            HanziCard(i + 1L, word, listOf("wǒ", "nǐ", "tā", "hǎo", "hē", "chá", "shuǐ","rén")[i], "перевод$i; значение$i")
        }
        val board = mutableStateOf<WordMatchingBoard?>(null)
        val spoken = mutableListOf<String>()
        val answers = mutableListOf<Pair<Long, Long>>()
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards, null, board.value, true, {}, { spoken += it }, {},
                { board.value = it }, { a, b, after -> answers += a to b; board.value = after; true }, {},
                { error("Eight unique readings must fit") }, pinyinMode = true)
        } } }
        rule.waitUntil(20_000) { board.value != null }
        rule.onNodeWithTag("matching.sound").assertIsDisplayed()
        val back = rule.onNodeWithTag("matching.back").fetchSemanticsNode().boundsInRoot
        assertEquals(back, rule.onNodeWithTag("matching.back").fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithTag("matching.next").assertIsDisplayed()
        rule.onNodeWithTag("matching.translation.1").assertTextContains("wǒ")
        for (id in 1L..8L) {
            rule.onNodeWithTag("matching.word.$id").performClick()
            rule.onNodeWithTag("matching.translation.$id").performClick()
        }
        rule.onNodeWithTag("matching.meaning.1",useUnmergedTree=true).assertIsDisplayed()
        rule.onNodeWithText("перевод0; значение0", useUnmergedTree=true).assertExists()
        rule.onNodeWithTag("matching.word.1").performClick()
        rule.onNodeWithTag("matching.translation.1").performClick()
        assertEquals(8, answers.size)
        assertEquals(cards.map { it.hanzi }+"我",spoken)
        rule.onNodeWithTag("matching.next").assertIsEnabled()
        rule.onNodeWithTag("training.ai").performClick()
        rule.onNodeWithTag("training.ai.error").assertExists()
        rule.onNodeWithTag("training.ai.memory").assertDoesNotExist()
        rule.onNodeWithTag("training.ai.hanzi").assertDoesNotExist()
        rule.onNodeWithTag("training.ai.error").performClick()
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun screenshot(name: String) {
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("screencap -p /data/local/tmp/$name.png")).use { it.readBytes() }
    }

    @Test fun eightPairsFitAndCompletedPairsAlignAtTopWithoutDoubleCredit() {
        val words = listOf("我喜欢喝茶", "狗", "牛", "马", "鱼", "鸟", "猪", "羊")
        val meanings = listOf("кот; кошка", "собака", "корова; бык", "лошадь", "рыба", "птица", "свинья", "овца")
        val cards = words.mapIndexed { i, word -> HanziCard(i + 1L, word, "pinyin$i", meanings[i]) }
        val board = mutableStateOf<WordMatchingBoard?>(null)
        val sound = mutableStateOf(true)
        val spoken = mutableListOf<String>()
        val answers = mutableListOf<Pair<Long, Long>>()
        var completed = false
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            WordMatchingExercise(cards, 1, board.value, sound.value, { sound.value = !sound.value }, { spoken += it }, {},
                { board.value = it }, { a, b, after -> answers += a to b; board.value = after; true }, { completed = true }, { error("Eight short pairs must fit") },
                hanziFontMode = HanziFontMode.HANDWRITTEN)
        } } }
        rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.word.8").fetchSemanticsNodes().isNotEmpty() }
        cards.forEach { card ->
            rule.onNodeWithTag("matching.word.${card.id}").assertIsDisplayed()
            rule.onNodeWithTag("matching.translation.${card.id}").assertIsDisplayed()
        }
        assertEquals(8, board.value!!.wordOrder.size)
        val firstRowTop = cards.minOf { rule.onNodeWithTag("matching.word.${it.id}").fetchSemanticsNode().boundsInRoot.top }
        val nextBounds = rule.onNodeWithTag("matching.next").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(cards.maxOf { rule.onNodeWithTag("matching.word.${it.id}").fetchSemanticsNode().boundsInRoot.bottom } <= nextBounds.top)
        val rowsBounds = rule.onNodeWithTag("matching.rows").fetchSemanticsNode().boundsInRoot
        assertEquals(rowsBounds.top, firstRowTop, 1f)
        assertEquals(rowsBounds.bottom, cards.maxOf { rule.onNodeWithTag("matching.word.${it.id}").fetchSemanticsNode().boundsInRoot.bottom }, 1f)
        assertFalse(rule.onNodeWithTag("matching.content").fetchSemanticsNode().config.contains(SemanticsActions.ScrollBy))
        fun layout(id: Long): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("matching.hanzi.$id", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        assertEquals(29f, layout(6).layoutInput.style.fontSize.value, 0.01f)
        assertFalse(layout(1).didOverflowWidth)
        val longWord = rule.onNodeWithTag("matching.hanzi.1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val counter = rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(longWord.right <= counter.left)
        rule.onNodeWithTag("matching.translation.2").performClick()
        rule.onNodeWithTag("matching.word.1").performClick()
        assertEquals(listOf(1L to 2L), answers)
        rule.onNodeWithTag("matching.word.1").assertIsEnabled()
        for (id in listOf(6L, 3L)) {
            rule.onNodeWithTag("matching.word.$id").performClick()
            rule.onNodeWithTag("matching.translation.$id").performClick()
            val left = rule.onNodeWithTag("matching.word.$id").fetchSemanticsNode().boundsInRoot
            val right = rule.onNodeWithTag("matching.translation.$id").fetchSemanticsNode().boundsInRoot
            assertEquals(left.top, right.top, 0.5f)
        }
        assertEquals(listOf(6L, 3L), board.value!!.wordOrder.take(2))
        assertEquals(listOf(6L, 3L), board.value!!.translationOrder.take(2))
        assertEquals(firstRowTop, rule.onNodeWithTag("matching.word.6").fetchSemanticsNode().boundsInRoot.top, 0.5f)
        assertEquals(29f, layout(6).layoutInput.style.fontSize.value, 0.01f)
        rule.onNodeWithTag("matching.pinyin.6", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("matching.word.6").performClick()
        rule.onNodeWithTag("matching.translation.6").performClick()
        assertEquals(3, answers.size)
        rule.onNodeWithTag("matching.feedback").assertDoesNotExist()
        assertTrue(spoken.contains("鸟"))
        rule.onNodeWithTag("matching.sound").performClick()
        for (id in (1L..8L).filterNot { it in setOf(6L, 3L) }) {
            rule.onNodeWithTag("matching.word.$id").performClick()
            rule.onNodeWithTag("matching.translation.$id").performClick()
            if (id == 1L) rule.onNodeWithTag("matching.translation.1").assertTextContains("кот; кошка")
        }
        assertEquals(9, answers.size)
        rule.onNodeWithTag("matching.next").assertIsEnabled().performClick()
        assertTrue(completed)
    }

    @Test fun sevenRowsNarrowWordsAndLiveCountsWithLongTranslationsAndLargeFont() {
        val cards = listOf("我喜欢喝茶", "狗", "牛", "马", "鱼", "鸟", "猪").mapIndexed { i, word ->
            HanziCard(i + 1L, word, "", "Перевод $i: значение слова и подробное пояснение")
        }
        val board = mutableStateOf<WordMatchingBoard?>(null)
        val counts = mutableStateOf(cards.associate { it.id to 4 })
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                WordMatchingExercise(cards, 1, board.value, false, {}, {}, {}, { board.value = it },
                    { left, right, after ->
                        counts.value = counts.value + listOf(left, right).distinct().associateWith {
                            if (left == right) counts.value.getValue(it) + 1 else (counts.value.getValue(it)-1).coerceAtLeast(0)
                        }
                        board.value = after
                        true
                    }, {}, { error("Seven pairs must be retained") }, correctCounts = counts.value,
                    learnedIds = counts.value.filterValues { it >= 5 }.keys)
            }
        } } }
        rule.waitUntil(20_000) { board.value != null }
        assertEquals(7, board.value!!.wordOrder.size)
        board.value!!.wordOrder.forEach { id ->
            rule.onNodeWithTag("matching.word.$id").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("matching.translation.$id").performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithTag("matching.next").assertIsDisplayed()
        rule.onNodeWithTag("matching.content").assertExists()
        val wordBounds = rule.onNodeWithTag("matching.word.1").performScrollTo().fetchSemanticsNode().boundsInRoot
        val translationBounds = rule.onNodeWithTag("matching.translation.1").performScrollTo().fetchSemanticsNode().boundsInRoot
        assertTrue(wordBounds.width < translationBounds.width)
        rule.onNodeWithTag("matching.word.1").performScrollTo()
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag("matching.hanzi.1", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().didOverflowWidth)
        rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).assertTextEquals("4")
        rule.onNodeWithTag("matching.word.1").performScrollTo().performClick()
        rule.onNodeWithTag("matching.translation.2").performScrollTo().performClick()
        rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).assertTextEquals("3")
        rule.onNodeWithTag("matching.count.2", useUnmergedTree = true).assertTextEquals("3")
        rule.onNodeWithTag("matching.word.1").performScrollTo().performClick()
        rule.onNodeWithTag("matching.translation.1").performScrollTo().performClick()
        rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).assertTextEquals("4")
        rule.onNodeWithTag("matching.word.4").performScrollTo().performClick()
        rule.onNodeWithTag("matching.translation.4").performScrollTo().performClick()
        rule.onNodeWithTag("matching.word.4").performScrollTo()
        rule.onNodeWithTag("matching.count.4", useUnmergedTree = true).assertTextEquals("5")
        val badge = rule.onNodeWithTag("matching.badge.4", useUnmergedTree = true).captureToImage().toPixelMap()
        // The pressed-state ripple can darken the shade; the badge must remain green, not blue.
        val badgeColor = badge[badge.width / 2, 3]
        assertTrue(badgeColor.green > badgeColor.red + 0.1f && badgeColor.green > badgeColor.blue + 0.1f)
        rule.onNodeWithTag("matching.word.1").performScrollTo()
        screenshot("hanzi-matching-large-font")
        // A badge must not add a separate text row to a compact, ordinary-size button.
        val compact = cards.mapIndexed { i, card -> card.copy(translation = "значение$i") }
        var pixelsPerDp = 1f
        rule.runOnUiThread {
            board.value = null
            rule.activity.setContent { MatchingTestScreen {
                pixelsPerDp = LocalDensity.current.density
                WordMatchingExercise(compact, 1, board.value, false, {}, {}, {}, { board.value = it },
                    { _, _, _ -> true }, {}, { error("Seven compact pairs must fit") }, correctCounts = counts.value,
                    learnedIds = counts.value.filterValues { it >= 5 }.keys)
            } }
        }
        rule.waitUntil(20_000) { board.value != null }
        rule.onNodeWithTag("matching.word.1").performScrollTo()
        val compactBounds = rule.onNodeWithTag("matching.word.1").fetchSemanticsNode().boundsInRoot
        assertTrue("Counter must not increase a compact button beyond 60 dp", compactBounds.height / pixelsPerDp <= 60f)
        val word = rule.onNodeWithTag("matching.hanzi.1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val count = rule.onNodeWithTag("matching.count.1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("Five characters must not overlap the badge", word.right <= count.left)
        screenshot("hanzi-matching-seven")
    }

    @Test fun fewerThanSevenPairsFallsBackWithoutSavingOrCreditingPairs() {
        val cards = listOf("猫", "狗", "牛", "马").mapIndexed { i, word ->
            HanziCard(i + 1L, word, "", "Перевод $i: " + "очень длинное пояснение ".repeat(12))
        }
        var unavailable = false
        rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                WordMatchingExercise(cards, 1, null, false, {}, {}, {},
                    { error("Oversized board must not be saved") }, { _, _, _ -> error("No answers expected") }, {}, { unavailable = true })
            }
        } } }
        rule.waitUntil(20_000) { unavailable }
        rule.onAllNodesWithTag("matching.next").assertCountEquals(0)
    }

    @Test fun mainTrainingRestoresCompletedPairWithoutSecondCreditAndAdvances() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val set = db.createSet("Matching training UI ${System.nanoTime()}", "")
            db.saveStudyOrder(db.getStudyOrder().map { it.copy(enabled=it.setId==set) })
            val ids = listOf("猫", "狗", "马", "鱼", "鸟", "牛", "羊", "兔").mapIndexed { i, word -> db.addCard(set, word, "test", "match $i", "") }
            db.saveScheduledCards(db.getScheduledCardsByIds(ids).map { it.copy(status = CardStatus.LEARNING, cycleCorrect = 4) })
            db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, ids, 0, WordMatchingBoard(ids, ids.reversed())))
            fun open() {
                val cards = db.getCards(set)
                val states = db.getScheduledCards(set)
                rule.runOnUiThread { rule.activity.setContent { MatchingTestScreen {
                    Training(cards, states, 7, set, null, null, LocalTrainingMode.WORDS, false, emptyList(), PhraseVocabulary(),
                        SchedulerConfig(workingStackSize = 8), 3, false, "ru", db, SystemTrainingClock, {}, {})
                } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.word.${ids[0]}").fetchSemanticsNodes().isNotEmpty() }
            }
            open()
            rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[0]}").performClick()
            rule.waitUntil(5_000) { db.getCardLearningDetails(ids[0]).schedule.status == CardStatus.REVIEW_WAITING }
            assertEquals(CardStatus.REVIEW_WAITING, db.getCardLearningDetails(ids[0]).schedule.status)
            val total = db.getCardLearningDetails(ids[0]).schedule.totalCorrect
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            open()
            // Completed pairs remain tappable for pronunciation and reading.
            rule.onNodeWithTag("matching.pinyin.${ids[0]}", useUnmergedTree = true).assertExists()
            rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
            rule.onNodeWithTag("matching.translation.${ids[0]}").performClick()
            assertEquals(total, db.getCardLearningDetails(ids[0]).schedule.totalCorrect)
            ids.drop(1).forEach { id ->
                rule.onNodeWithTag("matching.translation.$id").performClick()
                rule.onNodeWithTag("matching.word.$id").performClick()
                rule.waitUntil(5_000) { db.getCardLearningDetails(id).schedule.status == CardStatus.REVIEW_WAITING }
            }
            rule.onNodeWithTag("matching.next").performClick()
            rule.onNodeWithText("Все активные карточки ожидают следующего повторения.").assertIsDisplayed()
            assertNull(db.getTrainingSession()!!.matchingBoard)
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
}
