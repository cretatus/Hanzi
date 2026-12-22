package ru.kuzmin.hanzi.training

import kotlin.random.Random
import ru.kuzmin.hanzi.data.ExerciseType

/**
 * Configurable, deterministic model of a learner for long-running scheduler checks.
 * This is deliberately not presented as a scientific model of human memory: it makes
 * its assumptions explicit so test scenarios can vary them later.
 */
data class SimulatedLearnerProfile(
    val initialCorrectProbability: Double = 0.22,
    val improvementAfterCorrect: Double = 0.11,
    val improvementAfterError: Double = 0.04,
    val maximumCorrectProbability: Double = 0.94,
) {
    init {
        require(initialCorrectProbability in 0.0..1.0)
        require(improvementAfterCorrect >= 0 && improvementAfterError >= 0)
        require(maximumCorrectProbability in initialCorrectProbability..1.0)
    }
}

data class SimulationReport(
    val days: Int,
    val sessions: Int,
    val answers: Int,
    val correctAnswers: Int,
    val errors: Int,
    val statusCounts: Map<CardStatus, Int>,
    val exerciseCounts: Map<ExerciseType, Int>,
    val dueReviewsServed: Int,
    /** Moment when the last initially new card entered the active learning stack. */
    val allCardsIntroducedAtMillis: Long?,
    /** Moment when every card completed its first learning cycle and received a timer. */
    val allCardsCompletedInitialCycleAtMillis: Long?,
    /** Legacy report field: moment when every card has reached the annual review interval. */
    val allCardsMasteredAtMillis: Long?,
    /** Full deterministic trace for diagnosing scheduling and exercise-coverage issues. */
    val events: List<SimulationEvent>,
    /** Every occasion on which a never-seen card entered the active stack. */
    val introductions: List<SimulationCardIntroduction>,
) {
    val accuracy: Double get() = if (answers == 0) 0.0 else correctAnswers.toDouble() / answers

    val cardSummaries: List<SimulatedCardSummary> get() = events
        .groupBy { it.cardId }
        .map { (cardId, cardEvents) ->
            SimulatedCardSummary(
                cardId = cardId,
                presentations = cardEvents.size,
                correctAnswers = cardEvents.count { it.correct },
                errors = cardEvents.count { !it.correct },
                dueReviews = cardEvents.count { it.wasDueReview },
                exerciseTypes = cardEvents.map { it.exerciseType }.toSet(),
            )
        }
        .sortedBy { it.cardId }
}

/** One answer made by the synthetic learner; this is intentionally content-free and safe to log. */
data class SimulationEvent(
    val day: Int,
    val session: Int,
    val answeredAtMillis: Long,
    val cardId: Long,
    val exerciseType: ExerciseType,
    val correct: Boolean,
    val wasDueReview: Boolean,
    val wasNewlyIntroduced: Boolean,
    val workingStackSize: Int,
    val probabilityBeforeAnswer: Double,
    val stateBefore: CardStatus,
    val stateAfter: CardStatus,
)

data class SimulationCardIntroduction(
    val day: Int,
    val session: Int,
    val introducedAtMillis: Long,
    val cardId: Long,
)

data class SimulatedCardSummary(
    val cardId: Long,
    val presentations: Int,
    val correctAnswers: Int,
    val errors: Int,
    val dueReviews: Int,
    val exerciseTypes: Set<ExerciseType>,
)

/**
 * Drives the real [CardScheduler] on a virtual calendar.  It is intentionally UI-free:
 * thousands of simulated answers finish quickly, while UI tests cover screen actions.
 */
class LearningSimulation(
    initialCards: List<ScheduledCard>,
    private val scheduler: CardScheduler,
    private val clock: MutableTrainingClock,
    private val newCardPriority: Map<Long, Int> = emptyMap(),
    private val learner: SimulatedLearnerProfile = SimulatedLearnerProfile(),
    private val exerciseTypes: List<ExerciseType> = DEFAULT_EXERCISES,
    randomSeed: Int = 1,
) {
    private val random = Random(randomSeed)
    private val states = initialCards.associateBy { it.cardId }.toMutableMap()
    private val knowledge = initialCards.associate { it.cardId to learner.initialCorrectProbability }.toMutableMap()
    private val exerciseCounts = linkedMapOf<ExerciseType, Int>()
    private val events = mutableListOf<SimulationEvent>()
    private val introductions = mutableListOf<SimulationCardIntroduction>()
    private val introducedCardIds = mutableSetOf<Long>()
    private var answers = 0
    private var correctAnswers = 0
    private var dueReviewsServed = 0
    private var allCardsIntroducedAtMillis: Long? = null
    private var allCardsCompletedInitialCycleAtMillis: Long? = null
    private var allCardsMasteredAtMillis: Long? = null
    private var previousCardId: Long? = null
    private var previousExercise: ExerciseType? = null

    /** Simulates morning and evening sessions for [days] virtual days. */
    fun run(days: Int, answersPerSession: Int = 90): SimulationReport {
        require(days > 0 && answersPerSession > 0)
        repeat(days) { day ->
            clock.moveTo(day * DAY + 8 * HOUR)
            runSession(answerLimit = answersPerSession, day = day, session = 1)
            clock.moveTo(day * DAY + 20 * HOUR)
            runSession(answerLimit = answersPerSession, day = day, session = 2)
        }
        val errors = answers - correctAnswers
        return SimulationReport(
            days = days,
            sessions = days * 2,
            answers = answers,
            correctAnswers = correctAnswers,
            errors = errors,
            statusCounts = CardStatus.entries.associateWith { status -> states.values.count { it.status == status } },
            exerciseCounts = exerciseCounts.toMap(),
            dueReviewsServed = dueReviewsServed,
            allCardsIntroducedAtMillis = allCardsIntroducedAtMillis,
            allCardsCompletedInitialCycleAtMillis = allCardsCompletedInitialCycleAtMillis,
            allCardsMasteredAtMillis = allCardsMasteredAtMillis,
            events = events.toList(),
            introductions = introductions.toList(),
        )
    }

    fun cardStates(): List<ScheduledCard> = states.values.sortedBy { it.cardId }

    private fun runSession(answerLimit: Int, day: Int, session: Int) {
        repeat(answerLimit) {
            val newBeforeStack = states.values.filter { it.status == CardStatus.NEW }.mapTo(mutableSetOf()) { it.cardId }
            val before = states.values.filter { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= clock.nowMillis() }
                .mapTo(mutableSetOf()) { it.cardId }
            val stack = scheduler.buildWorkingStack(states.values.toList(), clock.nowMillis(), newCardPriority)
            stack.forEach { states[it.cardId] = it }
            stack.filter { it.cardId in newBeforeStack && introducedCardIds.add(it.cardId) }.forEach { card ->
                introductions += SimulationCardIntroduction(
                    day = day,
                    session = session,
                    introducedAtMillis = clock.nowMillis(),
                    cardId = card.cardId,
                )
            }
            recordMilestones()
            val activeIds = stack.filter { it.status == CardStatus.LEARNING }.map { it.cardId }
            if (activeIds.isEmpty()) return
            val cardId = scheduler.nextRound(activeIds, previousCardId, random).first()
            if (cardId in before) dueReviewsServed++

            val exercise = selectExercise()
            exerciseCounts[exercise] = (exerciseCounts[exercise] ?: 0) + 1
            val probability = knowledge.getValue(cardId)
            val correct = random.nextDouble() < probability
            knowledge[cardId] = (probability + if (correct) learner.improvementAfterCorrect else learner.improvementAfterError)
                .coerceAtMost(learner.maximumCorrectProbability)
            val stateBefore = states.getValue(cardId)
            val answeredAt = clock.nowMillis()
            val stateAfter = scheduler.answer(stateBefore, correct, answeredAt)
            states[cardId] = stateAfter
            events += SimulationEvent(
                day = day,
                session = session,
                answeredAtMillis = answeredAt,
                cardId = cardId,
                exerciseType = exercise,
                correct = correct,
                wasDueReview = cardId in before,
                wasNewlyIntroduced = cardId in newBeforeStack,
                workingStackSize = activeIds.size,
                probabilityBeforeAnswer = probability,
                stateBefore = stateBefore.status,
                stateAfter = stateAfter.status,
            )
            recordMilestones()
            answers++
            if (correct) correctAnswers++
            previousCardId = cardId
            clock.advanceBy(10_000L)
        }
    }

    private fun selectExercise(): ExerciseType {
        val choices = exerciseTypes.filter { it != previousExercise }.ifEmpty { exerciseTypes }
        return choices.random(random).also { previousExercise = it }
    }

    private fun recordMilestones() {
        if (allCardsIntroducedAtMillis == null && states.values.none { it.status == CardStatus.NEW }) {
            allCardsIntroducedAtMillis = clock.nowMillis()
        }
        if (allCardsCompletedInitialCycleAtMillis == null && states.values.all {
                it.status == CardStatus.MASTERED || it.successfulReviewCycles > 0
            }
        ) {
            allCardsCompletedInitialCycleAtMillis = clock.nowMillis()
        }
        if (allCardsMasteredAtMillis == null && states.values.all { it.reviewIntervalMillis >= ANNUAL_REVIEW_INTERVAL_MILLIS }) {
            allCardsMasteredAtMillis = clock.nowMillis()
        }
    }

    companion object {
        private const val HOUR = 60L * 60 * 1000
        private const val DAY = 24 * HOUR

        /** Core automatically selectable types; phrase and drawing availability is card-dependent. */
        val DEFAULT_EXERCISES = listOf(
            ExerciseType.HANZI_TO_TRANSLATION,
            ExerciseType.HANZI_TO_PINYIN,
            ExerciseType.HANZI_TO_TONES,
            ExerciseType.TRANSLATION_TO_HANZI,
            ExerciseType.PINYIN_TO_HANZI,
            ExerciseType.PINYIN_TO_TRANSLATION,
            ExerciseType.TRANSLATION_TO_PINYIN,
            ExerciseType.AUDIO_TO_HANZI,
            ExerciseType.AUDIO_TO_TRANSLATION,
        )
    }
}
