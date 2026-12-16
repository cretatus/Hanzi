package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class ExerciseCommentTest {
    @Test fun translationCopyHidesTheOrderedAnswerAndAiDescribesRussianTokensWithSpaces() {
        val task = makeTranslationTask("Я читаю книгу.", 0, emptyList(), { emptyList() })
        val phrase = DictionaryPhrase(1, 1, "", 1, "我看书。", "wǒ kàn shū", "Я читаю книгу.", "")
        val question = TrainingQuestion(HanziCard(1, "书", "shū", "книга"), ExerciseType.SENTENCE_TRANSLATION,
            phrase.content, task.words.joinToString(" "), emptyList(), phrase = phrase,
            orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
        val text = exerciseScreenText(question, null, emptyList(), false)
        assertTrue(text.contains(phrase.content))
        assertFalse(text.contains("Я читаю книгу."))
        val checked = exerciseCommentPrompt(question, question.correctAnswer, task.correctTokens)
        assertTrue(checked.contains("Ответ ученика: я читаю книгу"))
        assertFalse(checked.contains("0|я"))
    }
    @Test fun copyingUnansweredTemplateDoesNotRevealHiddenPhraseOrCard() {
        val task = makeSentenceOrderTask(listOf("我", "想", "喝", "茶"), "想", 0, emptyList(), random = kotlin.random.Random(0))
        val question = TrainingQuestion(HanziCard(1, "隐藏卡", "secret", "hidden meaning"), ExerciseType.SENTENCE_ORDER,
            "Я хочу пить чай", "我想喝茶", emptyList(),
            phrase = ru.kuzmin.hanzi.data.DictionaryPhrase(setId = 1, textKey = "", number = 1, content = "我想喝茶。", pinyin = "secret reading", translation = "Я хочу пить чай", construction = ""),
            orderingTokens = task.tokens, orderingAnswerSize = task.answerSize, sentenceOrderTask = task)
        val before = exerciseScreenText(question, null, emptyList(), true)
        assertFalse(before.contains("我想喝茶"))
        assertFalse(before.contains("secret"))
        assertFalse(before.contains("隐藏卡"))
        val after = exerciseScreenText(question, question.correctAnswer, task.correctTokens.filterIndexed { i, _ -> i in task.missingIndices }, true)
        assertTrue(after.contains("我想喝茶。"))
        assertFalse(after.contains("隐藏卡"))
    }

    private val card = HanziCard(123456, "想", "xiǎng", "хотеть", note = "Личная заметка — не отправлять")

    @Test fun unsubmittedQuestionDoesNotClaimAnErrorOrSendPrivateMetadata() {
        val question = TrainingQuestion(card, ExerciseType.HANZI_TO_TRANSLATION, "想", "ANSWER", listOf("вариант"))
        val text = exerciseCommentPrompt(question, null)
        assertTrue(text.contains("Ответ ещё не проверен"))
        assertTrue(text.contains("вариант"))
        assertFalse(text.contains("ANSWER"))
        assertFalse(text.contains("123456"))
        assertFalse(text.contains(card.note))
    }

    @Test fun checkedPhraseIncludesActualWrongOrderAndReferenceWithoutInternalTokenIds() {
        val task = makeSentenceOrderTask(listOf("我", "想", "喝茶"), "想", 0, emptyList())
        val phrase = DictionaryPhrase(1, 1, "private-key", 1, "我想喝茶。", "Wǒ xiǎng hē chá.", "Я хочу чай.", "")
        val question = TrainingQuestion(card, ExerciseType.SENTENCE_ORDER, phrase.translation, "我想喝茶", emptyList(),
            phrase = phrase, orderingTokens = task.tokens, orderingAnswerSize = 3, sentenceOrderTask = task)
        val text = exerciseCommentPrompt(question, "wrong", listOf("1|想", "0|我", "2|喝茶"))
        assertTrue(text.contains("Ответ ученика: 想我喝茶"))
        assertTrue(text.contains("Результат приложения: неверно"))
        assertTrue(text.contains("Правильный ответ приложения: 我想喝茶"))
        assertFalse(text.contains("private-key"))
        assertFalse(text.contains("1|想"))
    }

    @Test fun guidedWritingDoesNotClaimFailureOrPretendToSendAnImage() {
        val question = TrainingQuestion(card, ExerciseType.WRITE_HANZI, "", "想", emptyList(), writingHanzi = "想")
        val text = exerciseCommentPrompt(question, "tracing", writingResult = "обводка по подсказке, без зачёта")
        assertTrue(text.contains("Результат приложения: обводка по подсказке, без зачёта"))
        assertTrue(text.contains("не изображение"))
    }

    @Test fun matchingIncludesOnlyTheDisplayedBoardAndLastCheckedPair() {
        val second = HanziCard(2, "水", "shuǐ", "вода")
        val other = HanziCard(3, "秘密", "mìmì", "Не на экране")
        val text = matchingCommentPrompt(listOf(card, second, other), listOf(card.id, 2), listOf(2, card.id),
            emptySet(), card.id to 2L)
        assertTrue(text.contains("Последняя проверенная пара: 想 → вода"))
        assertTrue(text.contains("Результат приложения: неверно"))
        assertFalse(text.contains(other.hanzi))
    }
}
