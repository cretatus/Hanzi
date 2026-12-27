package ru.kuzmin.hanzi

import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.HandwrittenHanziKey
import ru.kuzmin.hanzi.ui.HandwrittenHanziFont
import ru.kuzmin.hanzi.ui.styledHanzi
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class HanziFontUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun wordStylesMatchingComparisonAndSettingsKeepTheirScopeAndStayStable() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "hanzi-font-${System.nanoTime()}").apply { mkdirs() }
        val db = HanziDatabase(object : ContextWrapper(target) {
            override fun getDatabasePath(name: String) = File(directory, name)
        })
        fun clear() { rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle() }
        try {
            val set = db.createSet("Font fixture", "")
            val words = listOf("你", "好", "学", "我", "喝", "茶", "水", "火")
            val readings = listOf("nǐ", "hǎo", "xué", "wǒ", "hē", "chá", "shuǐ", "huǒ")
            val ids = words.mapIndexed { i, word -> db.addCard(set, word, readings[i], "значение$i", "") }
            db.saveScheduledCards(ids.map { ScheduledCard(it, CardStatus.LEARNING) })
            for (mode in HanziFontMode.entries) {
                db.saveTrainingSettings(TrainingSettings(6, 20, autoPronounce = false, hanziFontMode = mode))
                assertEquals(mode, db.getTrainingSettings()!!.hanziFontMode)
            }
            val exported = JSONObject(db.exportProgressSnapshot()).getJSONObject("tables").getJSONArray("application_settings")
            assertTrue((0 until exported.length()).any { exported.getJSONObject(it).optString("key") == "hanzi_font_mode" })
            val text = styledHanzi("你 nǐ ты。", HandwrittenHanziFont)
            assertEquals(1, text.spanStyles.size)
            assertEquals(0, text.spanStyles.single().start)
            assertEquals(1, text.spanStyles.single().end)
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "font", number = 1, content = "你好。",
                pinyin = "nǐ hǎo", translation = "Привет", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", "你好", orderingTokens = words.take(2)))), ids.take(2))

            fun mountWord(mode: HanziFontMode, id: Long) {
                db.saveTrainingSession(TrainingSession(ExerciseType.HANZI_TO_TRANSLATION, listOf(id), 0))
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) {
                    Training(db.getCards(set), db.getScheduledCards(set), 7, set, null, null, LocalTrainingMode.WORDS,
                        false, emptyList(), PhraseVocabulary(words), SchedulerConfig(), 3, false, "ru", db,
                        MutableTrainingClock(System.currentTimeMillis()), {}, {}, hanziFontMode = mode)
                } } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.question").fetchSemanticsNodes().isNotEmpty() }
            }
            mountWord(HanziFontMode.MIXED, ids[0])
            rule.onNodeWithTag("training.question").assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, false))
            rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
            rule.onNodeWithTag("training.question").assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, false))
            rule.onNodeWithTag("hanzi.comparison.printed").assertExists()
            rule.onNodeWithTag("hanzi.comparison.handwritten").assertExists()
            rule.onNodeWithTag("training.next").performClick()
            rule.waitUntil(20_000) { db.getCardsByIds(listOf(ids[0])).single().correctAnswers == 1 }
            clear()

            mountWord(HanziFontMode.MIXED, ids[0])
            val before = rule.onNodeWithTag("training.question").fetchSemanticsNode().config[HandwrittenHanziKey]
            rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
            rule.onNodeWithTag("training.question").assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, before))
            clear()

            mountWord(HanziFontMode.HANDWRITTEN, ids[1])
            rule.onNodeWithTag("training.question").assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, true))
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag("training.question").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue(layouts.single().layoutInput.text.spanStyles.any { it.item.fontFamily == HandwrittenHanziFont })
            clear()

            rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) {
                Training(db.getCards(set), db.getScheduledCards(set), 7, set, set, "font", LocalTrainingMode.PHRASES,
                    true, db.getPhrases(set).filter { it.id == phrase }, PhraseVocabulary(words), SchedulerConfig(), 3, false,
                    "ru", db, MutableTrainingClock(System.currentTimeMillis()), {}, {}, hanziFontMode = HanziFontMode.HANDWRITTEN)
            } } } } }
            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.check").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("training.question").assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, false))
            clear()

            for (mode in listOf(HanziFontMode.MIXED, HanziFontMode.HANDWRITTEN)) {
                val cards = db.getCards(set)
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) {
                    var board by remember { mutableStateOf<WordMatchingBoard?>(WordMatchingBoard(ids, ids.reversed())) }
                    var previous by remember { mutableStateOf(emptySet<Long>()) }
                    WordMatchingExercise(cards, null, board, false, {}, {}, {}, { board = it },
                        { _, _, after -> board = after; previous = ids.toSet(); true }, {}, { error("Font matching unavailable") },
                        pinyinMode = true, hanziFontMode = mode, previouslyCorrectIds = previous)
                } } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.hanzi.${ids[0]}", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                val expected = mode == HanziFontMode.HANDWRITTEN
                ids.forEach { rule.onNodeWithTag("matching.hanzi.$it", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, expected)) }
                rule.onNodeWithTag("matching.word.${ids[0]}").performClick()
                rule.onNodeWithTag("matching.translation.${ids[0]}").performClick()
                ids.forEach { rule.onNodeWithTag("matching.hanzi.$it", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(HandwrittenHanziKey, expected)) }
                rule.onNodeWithTag("hanzi.comparison.handwritten").assertDoesNotExist()
                rule.onNodeWithTag("matching.meaning.${ids[0]}",useUnmergedTree=true).assertExists()
                clear()
            }
        } finally { runCatching { clear() }; db.close(); directory.deleteRecursively() }
    }
}
