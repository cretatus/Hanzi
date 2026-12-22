package ru.kuzmin.hanzi

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class PhraseMatchingUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun postMatchingDrillsExcludeFieldWordsAndReturnToWordsOrNewPhrases() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val set = db.createSet("Word drill UI ${System.nanoTime()}", "")
            // Skip U+9F99: it has bundled handwriting data.
            val words = (0 until 12).map { (0x9F90 + if (it >= 9) it + 1 else it).toChar().toString().repeat(2) }
            val ids = words.mapIndexed { i, word -> db.addCard(set, word, "test", "Проверочное значение $i", "") }
            val phrase = db.savePhrase(DictionaryPhrase(setId = set, textKey = "drill", number = 1,
                content = words.take(3).joinToString("") + "。", pinyin = "", translation = "Проверка серии", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", words.take(3).joinToString(""), orderingTokens = words.take(3)))), ids.take(3))
            for ((mode, enabled) in listOf(LocalTrainingMode.WORDS to true, LocalTrainingMode.NEW_PHRASES to true, LocalTrainingMode.WORDS to false)) {
                db.writableDatabase.execSQL("UPDATE card_scheduler SET status='MASTERED'")
                db.saveScheduledCards(ids.map { ScheduledCard(it, CardStatus.LEARNING) })
                val initialBoardIds = ids.take(7)
                db.saveTrainingSession(TrainingSession(ExerciseType.WORD_MATCH, listOf(ids.last()), 0,
                    WordMatchingBoard(initialBoardIds, initialBoardIds.reversed()),
                    PhraseMatchingQueue(initialBoardIds, requiredIds = ids.take(3))))
                fun mount() = rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding -> Surface(Modifier.fillMaxSize().padding(padding)) {
                    Training(db.getCards(set), db.getLocalScheduledTrainingCards(set), 7, set, if (mode == LocalTrainingMode.WORDS) null else set, "drill", mode,
                        true, db.getPhrases(set), PhraseVocabulary(words), SchedulerConfig(), 3, false, "ru", db,
                        MutableTrainingClock(System.currentTimeMillis()), {}, {}, wordExercisesAfterMatching = enabled)
                } } } } }
                mount()
                if (mode != LocalTrainingMode.WORDS) {
                    rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.token.0").fetchSemanticsNodes().isNotEmpty() }
                    (0..2).forEach { rule.onNodeWithTag("training.order.token.$it").performScrollTo().performClick() }
                    rule.onNodeWithTag("training.order.check").performClick()
                    rule.onNodeWithTag("training.next").performClick()
                }
                rule.waitUntil(20_000) { boardIds().size >= 7 }
                val shown = boardIds()
                val drillCount = shown.size - 3
                shown.forEach { id ->
                    rule.onNodeWithTag("matching.word.$id").performClick()
                    rule.onNodeWithTag("matching.translation.$id").performClick()
                    rule.waitUntil(20_000) { rule.onAllNodesWithTag("matching.saving").fetchSemanticsNodes().isEmpty() }
                }
                val lastAnswer = db.readableDatabase.rawQuery("SELECT COALESCE(MAX(id),0) FROM training_answers", null).use { it.moveToFirst(); it.getLong(0) }
                rule.onNodeWithTag("matching.next").performClick()
                if (enabled) {
                    rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.wordDrill").fetchSemanticsNodes().isNotEmpty() }
                    for (remaining in drillCount downTo 1) {
                        rule.onNodeWithTag("training.wordDrill.remaining").assertTextEquals("$remaining/$drillCount")
                        val card = rule.onAllNodes(SemanticsMatcher("current card") {
                            it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.card.")
                        }).fetchSemanticsNodes().single().config[SemanticsProperties.TestTag].substringAfterLast('.').toLong()
                        assertFalse(card in shown)
                        rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.answer.correct").fetchSemanticsNodes().isNotEmpty() }
                        rule.onNodeWithTag("training.answer.correct").performScrollTo().performClick()
                        rule.onNodeWithTag("training.next").performClick()
                        rule.waitUntil(20_000) {
                            rule.onAllNodesWithTag("training.wordDrill.remaining").fetchSemanticsNodes().firstOrNull()
                                ?.config?.getOrElse(SemanticsProperties.Text) { emptyList() }?.joinToString("") { it.text } != "$remaining/$drillCount"
                        }
                        if (remaining == drillCount && mode == LocalTrainingMode.WORDS) {
                            rule.runOnUiThread { rule.activity.setContent {} }
                            rule.waitForIdle()
                            mount()
                            rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.wordDrill.remaining").fetchSemanticsNodes().isNotEmpty() }
                        }
                    }
                }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.wordDrill").fetchSemanticsNodes().isEmpty() }
                db.readableDatabase.rawQuery("SELECT card_id,exercise_type FROM training_answers WHERE id>?", arrayOf(lastAnswer.toString())).use {
                    assertEquals(if (enabled) drillCount else 0, it.count)
                    while (it.moveToNext()) {
                        assertFalse(it.getLong(0) in shown)
                        assertTrue(ExerciseType.valueOf(it.getString(1)) in setOf(ExerciseType.HANZI_TO_TRANSLATION,
                            ExerciseType.HANZI_TO_PINYIN, ExerciseType.HANZI_TO_TONES, ExerciseType.PINYIN_TO_HANZI,
                            ExerciseType.PINYIN_TO_TRANSLATION, ExerciseType.TRANSLATION_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN,
                            ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION, ExerciseType.WRITE_HANZI))
                        assertFalse(ExerciseType.valueOf(it.getString(1)).isWordMatching())
                    }
                }
                if (mode != LocalTrainingMode.WORDS) rule.onNodeWithTag("training.order.check").assertExists()
                rule.runOnUiThread { rule.activity.setContent {} }
                rule.waitForIdle()
            }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }
            rule.waitForIdle()
            db.importProgressSnapshot(baseline)
            db.close()
        }
    }
    @Test fun fillerGraduatingAfterCorrectPairDoesNotInvalidateCurrentField() {
        val cards = listOf("猫", "狗", "马", "鱼", "鸟", "牛", "羊").mapIndexed { i, word ->
            HanziCard(i + 1L, word, "test", "значение$i")
        }
        val scheduler = CardScheduler()
        var unavailable = false
        var completed = false
        rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                var queue by remember { mutableStateOf(PhraseMatchingQueue(listOf(1L, 2L, 3L))) }
                var board by remember { mutableStateOf<WordMatchingBoard?>(null) }
                var states by remember { mutableStateOf(cards.associate { it.id to ScheduledCard(it.id,
                    CardStatus.LEARNING, cycleCorrect = 4) }) }
                val fillers = states.values.filter { it.cardId !in queue.wordIds && it.status == CardStatus.LEARNING }.map { it.cardId }
                WordMatchingExercise(phraseMatchingContent(cards.take(3), cards, queue.remainingIds, fillers, board),
                    null, board, false, {}, {}, {},
                    onReady = { board = it; queue = queue.start(it) },
                    onPair = { left, right, after ->
                        states = states + listOf(left, right).distinct().associateWith {
                            scheduler.answerPhraseMatching(states.getValue(it), left == right, 100)
                        }
                        if (left == right) assertEquals(CardStatus.REVIEW_WAITING, states.getValue(left).status)
                        board = after
                        true
                    }, onNext = { completed = true }, onUnavailable = { unavailable = true }, requiredIds = queue.remainingIds)
            }
        } } } }
        rule.waitUntil(10_000) { boardIds().size == 7 }
        // The first pair is a stack filler, not a word belonging to the phrase.
        for (id in listOf(4L, 1L, 2L, 3L, 5L, 6L, 7L)) {
            rule.onNodeWithTag("matching.word.$id").performScrollTo().performClick()
            rule.onNodeWithTag("matching.translation.$id").performScrollTo().performClick()
            rule.waitForIdle()
            assertFalse(unavailable)
            assertEquals(7, boardIds().size)
            rule.onNodeWithTag("matching.word.$id").assertIsNotEnabled()
        }
        rule.onNodeWithTag("matching.next").performScrollTo().performClick()
        assertTrue(completed)
        rule.runOnUiThread { rule.activity.setContent {} }
    }
    private fun boardIds() = rule.onAllNodes(SemanticsMatcher("matching words") {
        it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("matching.word.")
    }).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag].substringAfterLast('.').toLong() }

    @Test fun allAndNewModesCoverPhraseAndDistractorsRespectErrorsAndDisabledSetting() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val baseline = db.exportProgressSnapshot()
        try {
            val set = db.createSet("Phrase matching UI ${System.nanoTime()}", "")
            val words = listOf("猫", "狗", "马", "鱼", "鸟", "牛", "羊", "猪")
            val extras = listOf("猫甲", "狗乙", "牛丙", "羊丁", "鱼戊")
            val ids = (words + extras).mapIndexed { index, word -> db.addCard(set, word, "test", "Длинный перевод слова $index для проверки прокрутки. ".repeat(3), "") }
            val fillerIds = listOf("甲乙", "丙丁", "戊己", "庚辛", "壬癸").mapIndexed { i, word ->
                db.addCard(set, word, "test", "дополнение$i", "")
            }
            val content = words.joinToString("")
            val phraseId = db.savePhrase(DictionaryPhrase(setId = set, textKey = "ui", number = 1,
                content = "$content。", pinyin = "", translation = "Проверка слов фразы", construction = "",
                exerciseData = mapOf(ExerciseType.SENTENCE_ORDER to PhraseExerciseData("", content, orderingTokens = words))), ids.take(8))
            for ((mode, enabled, wrong) in listOf(Triple(LocalTrainingMode.PHRASES, true, false),
                Triple(LocalTrainingMode.NEW_PHRASES, true, false), Triple(LocalTrainingMode.PHRASES, false, false),
                Triple(LocalTrainingMode.PHRASES, true, true))) {
                db.recordPhraseAnswer(phraseId, false)
                db.recordSentenceOrderAnswer(phraseId, false)
                repeat(10) { db.recordPhraseAnswer(phraseId, true); db.recordSentenceOrderAnswer(phraseId, true, true) }
                val now = System.currentTimeMillis()
                db.saveScheduledCards(db.getScheduledCardsByIds(ids).map { it.copy(status = CardStatus.REVIEW_WAITING,
                    nextReviewAt = now + 10000000, globalCorrectStreak = 5, totalCorrect = 5) })
                db.saveScheduledCards(db.getScheduledCardsByIds(fillerIds).map { it.copy(status = CardStatus.LEARNING, cycleCorrect = 0, nextReviewAt = 0) })
                var completed = false
                val initial = db.getCards(set).filter { it.id in ids.take(8) }
                val schedules = db.getLocalScheduledTrainingCards(set)
                val phrases = db.getPhrases(set)
                rule.runOnUiThread { rule.activity.setContent { HanziTheme { Scaffold { padding ->
                    Surface(Modifier.fillMaxSize().padding(padding)) {
                        Training(initial, schedules, 1, null, set, "test", mode, true, phrases,
                            PhraseVocabulary(words + extras), SchedulerConfig(), 11, false, "ru", db,
                            MutableTrainingClock(now), {}, { completed = true }, matchWordsAfterPhrase = enabled, wordExercisesAfterMatching = false)
                    }
                } } } }
                rule.waitUntil(20_000) { rule.onAllNodesWithTag("training.order.token.0").fetchSemanticsNodes().isNotEmpty() }
                // Ten previous full successes produce all five distractors.
                assertEquals(13, rule.onAllNodes(SemanticsMatcher("tokens") {
                    it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.order.token.")
                }).fetchSemanticsNodes().size)
                rule.onAllNodesWithText("Проверка слов фразы").assertCountEquals(0)
                val answerOrder = if (wrong) listOf(1, 0) + (2..7) else words.indices.toList()
                for (index in answerOrder) rule.onNodeWithTag("training.order.token.$index").performScrollTo().performClick()
                rule.onNodeWithTag("training.order.check").performScrollTo().performClick()
                rule.onNodeWithText("Проверка слов фразы").assertExists()
                rule.onNodeWithTag("training.next").performScrollTo().performClick()
                if (enabled) {
                    rule.waitUntil(20_000) { boardIds().isNotEmpty() }
                    assertFalse(completed)
                    val seen = mutableSetOf<Long>()
                    var fields = 0
                    while (!completed && (fields == 0 || boardIds().isNotEmpty())) {
                        val board = boardIds()
                        if (board.isEmpty()) { rule.waitUntil(20_000) { completed || boardIds().isNotEmpty() }; continue }
                        assertEquals(7, board.size)
                        assertTrue(board.all { it in ids || it in fillerIds })
                        if (fields == 0) {
                            rule.onNodeWithTag("matching.word.${board[0]}").performScrollTo().performClick()
                            rule.onNodeWithTag("matching.translation.${board[1]}").performScrollTo().performClick()
                            board.take(2).forEach {
                                assertEquals(CardStatus.LEARNING, db.getCardLearningDetails(it).schedule.status)
                                assertEquals(0, db.getCardLearningDetails(it).schedule.cycleCorrect)
                            }
                        }
                        for (id in board) {
                            rule.onNodeWithTag("matching.word.$id").performScrollTo().performClick()
                            rule.onNodeWithTag("matching.translation.$id").performScrollTo().performClick()
                        }
                        assertTrue(seen.intersect(board.filter { it in ids }.toSet()).isEmpty())
                        seen += board.filter { it in ids }
                        fields++
                        rule.onNodeWithTag("matching.next").performScrollTo().performClick()
                        rule.waitUntil(20_000) { completed || boardIds().toSet() != board.toSet() }
                    }
                    assertEquals(ids.toSet(), seen)
                    assertTrue(fields >= 2)
                    assertEquals(if (wrong) 0 else 11, db.getPhraseLearningStreaks()[phraseId])
                    if (wrong) {
                        assertFalse(completed)
                        // The failed phrase remains first; difficulty resets and translation returns.
                        rule.onNodeWithText("Проверка слов фразы").assertExists()
                        assertEquals(3, rule.onAllNodes(SemanticsMatcher("retry tokens") {
                            it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("training.order.token.")
                        }).fetchSemanticsNodes().size)
                    }
                } else {
                    rule.waitUntil(20_000) { completed }
                    rule.onAllNodesWithTag("matching.screen").assertCountEquals(0)
                }
                rule.runOnUiThread { rule.activity.setContent {} }
                rule.waitForIdle()
            }
        } finally {
            rule.runOnUiThread { rule.activity.setContent {} }; rule.waitForIdle()
            db.importProgressSnapshot(baseline); db.close()
        }
    }
}
