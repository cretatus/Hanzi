package ru.kuzmin.hanzi.training

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.data.ExerciseType.*

class AnswerPolicyTest {
    private val learning = ScheduledCard(1,CardStatus.LEARNING)
    private val learned = ScheduledCard(2,CardStatus.MASTERED)
    private fun route(mode: CardAnswerMode, card: ScheduledCard = learning,
        type: ExerciseType = HANZI_TO_TRANSLATION, correct: Boolean = true, credit: Int = 1) =
        cardAnswerRoute(mode,card,type,correct,credit,now=100L)

    @Test fun ordinaryCreditAndSpecialCases() {
        assertEquals(CardAnswerRoute.INDIVIDUAL,route(CardAnswerMode.ORDINARY))
        assertEquals(CardAnswerRoute.UNCHANGED,route(CardAnswerMode.ORDINARY,type=SENTENCE_STEPS))
        assertEquals(CardAnswerRoute.CLEAR_FIRST_REVIEW,route(CardAnswerMode.ORDINARY,type=SENTENCE_TRANSLATION,correct=false))
        assertEquals(CardAnswerRoute.HINT,route(CardAnswerMode.ORDINARY,type=WRITE_HANZI,credit=-1))
        assertEquals(CardAnswerRoute.MATCHING,route(CardAnswerMode.EXTRA_SERIES,learned))
    }

    @Test fun guidedNeverScoresButCorrectionAndStudyDo() {
        assertEquals(CardAnswerRoute.UNCHANGED,route(CardAnswerMode.GUIDED,correct=false))
        assertEquals(CardAnswerRoute.INDIVIDUAL,route(CardAnswerMode.CORRECTION))
        assertEquals(CardAnswerRoute.INDIVIDUAL,route(CardAnswerMode.STUDY))
        assertEquals(CardAnswerRoute.PREPARED_MATCHING,route(CardAnswerMode.STUDY,learned))
        assertEquals(CardAnswerRoute.VOLUNTARY,route(CardAnswerMode.VOLUNTARY,learned))
    }
}
