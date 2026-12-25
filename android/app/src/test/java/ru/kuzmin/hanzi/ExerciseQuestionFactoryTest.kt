package ru.kuzmin.hanzi

import org.junit.Assert.*
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType.*
import ru.kuzmin.hanzi.data.HanziCard

class ExerciseQuestionFactoryTest {
    private val anchor = HanziCard(1,"你好","nǐ hǎo","hello")
    private val vocabulary = listOf(anchor,
        HanziCard(2,"再见","zàijiàn","goodbye"), HanziCard(3,"谢谢","xièxie","thanks"),
        HanziCard(4,"朋友","péngyou","friend"), HanziCard(5,"老师","lǎoshī","teacher"),
        HanziCard(6,"学生","xuésheng","student"))

    @Test fun ordinaryChoicesKeepExactCardIdentityAndOnlyOneCorrectAnswer() {
        val question = makeQuestion(anchor,vocabulary,emptyList(),vocabulary,HANZI_TO_TRANSLATION)
        assertEquals(anchor.hanzi,question.question)
        assertEquals(5,question.options.size)
        assertEquals(5,question.options.toSet().size)
        assertEquals(1,question.options.count { it==question.correctAnswer })
        assertEquals(anchor,question.optionCards[question.correctAnswer])
        assertEquals(question.options.toSet(),question.optionCards.keys)
    }

    @Test fun aMissingContextFallsBackToAnOrdinaryQuestion() {
        val question = makeQuestion(anchor,emptyList(),emptyList(),vocabulary,SENTENCE_ORDER)
        assertEquals(HANZI_TO_TRANSLATION,question.type)
        assertNull(question.phrase)
        assertEquals(anchor,question.optionCards[question.correctAnswer])
    }

    @Test fun writingUsesTheSelectedCharacterAndItsOwnStrokeProgress() {
        val question = makeQuestion(anchor,emptyList(),emptyList(),vocabulary,WRITE_HANZI,
            writableHanzi=setOf("你","好"),writingCharacterFor={ it.last() },writingRequiredTailFor={ if(it=="好") 4 else 1 })
        assertEquals("好",question.writingHanzi)
        assertEquals(1,question.writingCharacterIndex)
        assertEquals(2,question.writingCharacterTotal)
        assertEquals(4,question.writingRequiredTailStrokes)
    }

    @Test fun typedAnswersDoNotGenerateDistractors() {
        val hanzi = makeQuestion(anchor,emptyList(),emptyList(),vocabulary,KEYBOARD_HANZI)
        val pinyin = makeQuestion(anchor,emptyList(),emptyList(),vocabulary,KEYBOARD_PINYIN)
        assertEquals(anchor.hanzi,hanzi.correctAnswer)
        assertEquals(anchor.pinyin,pinyin.correctAnswer)
        assertTrue(hanzi.options.isEmpty())
        assertTrue(pinyin.options.isEmpty())
    }

    @Test fun wordAssemblyHasTenDistractorsAndOneCompleteTarget() {
        val question = makeQuestion(anchor,vocabulary,emptyList(),vocabulary,WORD_ASSEMBLY)
        val task = checkNotNull(question.sentenceOrderTask)
        assertEquals(2,task.answerSize)
        assertEquals(10,task.tokens.size-task.answerSize)
        assertTrue(task.isCorrect(task.correctTokens))
    }
}
