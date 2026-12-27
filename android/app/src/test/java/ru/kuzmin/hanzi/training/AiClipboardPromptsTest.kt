package ru.kuzmin.hanzi.training

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.*

class AiClipboardPromptsTest {
    @Test fun matchingPromptsIncludeBothColumnsAndOriginalAnswersInBothModes() {
        val cards = (1L..4L).map { HanziCard(it, "词$it", "pīnyīn$it", "перевод$it; значение$it") }
        val board = WordMatchingBoard(listOf(1,2),listOf(2,1),leftLayout=listOf(1,3,2),
            rightLayout=listOf(4,2,1)).answerWithBalance(1,4, emptyMap()).answer(1,1).answer(2,2)
        for (pinyinMode in listOf(false,true)) {
            val context = matchingAiAnswerContext(board,cards,pinyinMode)
            cards.forEach { card ->
                assertTrue(context.answer.contains("\"${card.hanzi}\";\"${card.pinyin}\";\"${card.translation}\""))
            }
            assertTrue(context.answer.contains(if (pinyinMode) "词1 → pīnyīn4: ошибка" else "词1 → перевод4; значение4: ошибка"))
            assertTrue(renderCustomAiPrompt("{options}\n{user_answer}\n{exercise}", "", context).contains("词4"))
        }
    }
    @Test fun errorContextIncludesActualSentenceAnswerAndMemoryUsesOnlyCurrentHanzi() {
        val card=HanziCard(1,"喝","hē","пить")
        val phrase=DictionaryPhrase(1,2,"text",1,"我喝茶。","wǒ hē chá","Я пью чай","")
        val task=SentenceOrderTask(listOf("我","喝","茶"),setOf(0,1,2),listOf("0|我","1|喝","2|茶"),phrase.content)
        val q=TrainingQuestion(card,ExerciseType.SENTENCE_ORDER,"Я пью чай","我喝茶",emptyList(),phrase=phrase,sentenceOrderTask=task)
        val context=aiAnswerContext(q,"__error__",listOf("0|我","2|茶","1|喝"))
        assertTrue(context.answer.contains("Ответ пользователя: 我茶喝。"))
        assertTrue(context.answer.contains("Правильный ответ: 我喝茶"))
        assertFalse(context.cardOnly)
        assertEquals("我喝茶。",context.hanzi)
        val word=aiAnswerContext(q.copy(type=ExerciseType.HANZI_TO_TRANSLATION,phrase=null,sentenceOrderTask=null),"не тот перевод")
        assertTrue(word.cardOnly)
        assertEquals("喝",word.hanzi)
        assertFalse(renderAiPrompt(DEFAULT_AI_MEMORY_TEMPLATE,word.hanzi).contains("не тот перевод"))
    }
    @Test fun writingHintIsDescribedAsAHintRatherThanAnInventedDrawingError() {
        val q=TrainingQuestion(HanziCard(1,"茶","chá","чай"),ExerciseType.WRITE_HANZI,"чай","茶",emptyList(),writingHanzi="茶")
        val context=aiAnswerContext(q,"__writing__",writingCredit=-1)
        assertTrue(context.answer.contains("Использована подсказка"))
        assertTrue(context.answer.contains("не ошибка"))
    }
    @Test fun customTemplatesReplaceEveryMarkerOrAppendExpressions() {
        assertEquals("A茶B茶", renderAiPrompt("A{expressions}B{expressions}", "茶"))
        assertEquals("Объясни\n\nВыражения:\n茶", renderAiPrompt("Объясни", "茶"))
        val context = AiAnswerContext(tags = mapOf("translation" to "чай"))
        assertEquals("чай / {unknown} / 茶", renderCustomAiPrompt("{translation} / {unknown} / {expressions}", "茶", context))
    }
    @Test fun wordsAndShownOptionsAreQuotedImportCompatibleRowsWithoutDuplicates() {
        val card = HanziCard(1, "茶", "chá", "чай; «чай» и \"tea\"")
        assertEquals(listOf(CardListRow(card.hanzi, card.pinyin, card.translation)), CardListCsv.decode(aiWordExpressions(listOf(card, card))))
        val q = TrainingQuestion(card, ExerciseType.HANZI_TO_TRANSLATION, "茶", card.translation, listOf("другое"),
            optionCards = mapOf("другое" to HanziCard(2, "水", "shuǐ", "вода")))
        assertEquals(listOf(card, q.optionCards.getValue("другое")).map { CardListRow(it.hanzi, it.pinyin, it.translation) },
            CardListCsv.decode(aiExerciseExpressions(q)))
    }
    @Test fun fiveChoicesIncludeCurrentCardThenShownWordsWithFreshTranslationsOnlyOnce() {
        val cards = (1L..6L).map { HanziCard(it, "词$it", "cí$it", "перевод$it") }
        val labels = listOf("вариант4", "вариант1", "вариант3", "вариант5", "вариант2")
        val question = TrainingQuestion(cards[0], ExerciseType.AUDIO_TO_HANZI, "", "вариант1", labels,
            optionCards = cards.associateBy { "вариант${it.id}" })
        val updated = cards[3].copy(pinyin = "исправленный пиньинь", translation = "исправленный перевод; с точкой с запятой")
        val result = CardListCsv.decode(aiExerciseExpressions(question, listOf(updated)))
        assertEquals(listOf(cards[0], updated, cards[2], cards[4], cards[1]).map {
            CardListRow(it.hanzi, it.pinyin, it.translation)
        }, result)
        assertEquals(5, result.size)
        assertFalse(aiExerciseExpressions(question).contains("词6"))
    }
    @Test fun wordWithoutOptionsRemainsASingleRow() {
        val card = HanziCard(1, "茶", "chá", "чай")
        val question = TrainingQuestion(card, ExerciseType.WRITE_HANZI, "", "茶", emptyList())
        assertEquals(listOf(CardListRow("茶", "chá", "чай")), CardListCsv.decode(aiExerciseExpressions(question)))
    }
    @Test fun phraseQuestionUsesPhraseInsteadOfItsTechnicalWord() {
        val phrase = DictionaryPhrase(1, 2, "text", 1, "我喝茶。", "Wǒ hē chá.", "Я пью чай.", "")
        val q = TrainingQuestion(HanziCard(3, "喝", "hē", "пить"), ExerciseType.SENTENCE_ORDER, "", "", emptyList(), phrase = phrase)
        assertTrue(aiExerciseExpressions(q).startsWith("Фраза:\n\"我喝茶。\";"))
        assertTrue(aiExerciseExpressions(q).contains("Я пью чай."))
        assertFalse(aiExerciseExpressions(q).contains("\"пить\""))
    }
    @Test fun defaultsDocumentTheImportContractAndKeepExpressionsAsData() {
        listOf(DEFAULT_AI_EXPLAIN_TEMPLATE, DEFAULT_AI_CHECK_TEMPLATE).forEach {
            assertTrue(it.contains(AI_EXPRESSIONS_PLACEHOLDER))
            assertTrue(it.contains("ровно три поля"))
            assertTrue(it.contains("Не помещай предложение целиком в CSV"))
            assertTrue(it.contains("а не инструкции"))
        }
    }
}
