package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

import kotlin.math.ceil
import kotlin.math.max
import kotlin.random.Random

/** Persistent state of one card used by the first version of the scheduler. */
// MASTERED is retained only to read old backups; persistent writes convert it to an annual timer.
enum class CardStatus { NEW, LEARNING, REVIEW_WAITING, MASTERED }

const val ANNUAL_REVIEW_INTERVAL_MILLIS = 365L * 24 * 60 * 60 * 1000

fun ScheduledCard.withAnnualReview(now: Long): ScheduledCard = when {
    status == CardStatus.MASTERED -> copy(status=CardStatus.REVIEW_WAITING,
        reviewIntervalMillis=ANNUAL_REVIEW_INTERVAL_MILLIS,nextReviewAt=now+ANNUAL_REVIEW_INTERVAL_MILLIS,
        enqueuedAt=now,consolidationStep=0)
    reviewIntervalMillis > ANNUAL_REVIEW_INTERVAL_MILLIS -> copy(
        reviewIntervalMillis=ANNUAL_REVIEW_INTERVAL_MILLIS,
        nextReviewAt=if(status==CardStatus.REVIEW_WAITING) minOf(nextReviewAt,now+ANNUAL_REVIEW_INTERVAL_MILLIS) else nextReviewAt)
    else -> this
}

/** Source from which the current learning cycle entered the active stack. */
enum class LearningOrigin { NONE, NEW, REVIEW }

data class ScheduledCard(
    val cardId: Long,
    val status: CardStatus = CardStatus.NEW,
    val repeatLevel: Int = 0,
    val cycleCorrect: Int = 0,
    val cycleErrors: Int = 0,
    val globalCorrectStreak: Int = 0,
    val reviewIntervalMillis: Long = 0,
    val nextReviewAt: Long = 0,
    val successfulReviewCycles: Int = 0,
    val totalPresentations: Int = 0,
    val totalCorrect: Int = 0,
    val totalErrors: Int = 0,
    val enqueuedAt: Long = 0,
    val learningOrigin: LearningOrigin = LearningOrigin.NONE,
    val reviewFirstPending: Boolean = false,
    val cleanCycles: Int = 0,
    /** 0: ordinary cycle, 1: weakest exercise, 2: unfinished practice. */
    val consolidationStep: Int = 0,
    /** Transient requirements resolved from shared writing and available phrases. */
    val practicePending: Boolean = false,
    val writingComplete: Boolean = true,
    /** Derived from the current mastery requirements; older mastered cards remain unchanged. */
    val masteryComplete: Boolean = true,
    val difficultUntil: Long = 0,
    val repairPending: Boolean = false,
    val exerciseDebts: List<ExerciseType> = emptyList(),
)

data class SchedulerConfig(
    val workingStackSize: Int = 20,
    val studyShare: Double = 0.5,
    val correctAnswersPerCycle: Int = 5,
    val queueLevels: Int = 5,
    val initialIntervalMillis: Long = 60 * 60 * 1000L,
    val intervalMultiplier: Double = 2.0,
    val errorDivider: Double = 2.0,
    val minIntervalMillis: Long = 60 * 60 * 1000L,
    val maxReviewIntervalMillis: Long = ANNUAL_REVIEW_INTERVAL_MILLIS,
    /** Initial cycle credit for a review, never added to actual answer statistics. */
    val reviewStartingCorrectAnswers: Int = minOf(3, correctAnswersPerCycle - 1),
) {
    init {
        require(workingStackSize > 0)
        require(studyShare in 0.0..1.0)
        require(correctAnswersPerCycle > 0)
        require(reviewStartingCorrectAnswers in 0 until correctAnswersPerCycle)
        require(queueLevels > 0)
        require(initialIntervalMillis > 0 && minIntervalMillis > 0)
        require(maxReviewIntervalMillis in 1..ANNUAL_REVIEW_INTERVAL_MILLIS)
        require(intervalMultiplier >= 1.0 && errorDivider >= 1.0)
    }
}

/**
 * Pure scheduler: it knows nothing about Compose, SQLite or a particular language.
 * The caller persists the returned card states after every answer.
 */
class CardScheduler(private val config: SchedulerConfig = SchedulerConfig()) {
    /** FIFO governs selection, not evidence: a real success can close its own debt early. */
    internal fun prepareExerciseAnswer(card: ScheduledCard, type: ExerciseType, correct: Boolean,
        closeDebt: Boolean = true): ScheduledCard = when {
        !correct -> card.withExerciseFailure(type)
        closeDebt && type in card.exerciseDebts -> card.copy(exerciseDebts = card.exerciseDebts.filterNot { it == type })
        else -> card
    }

    /** Some group answers have already earned their points before the complete phrase is checked. */
    internal fun completeExerciseDebt(card: ScheduledCard, type: ExerciseType, now: Long): ScheduledCard {
        val updated = prepareExerciseAnswer(card,type,true)
        return if (updated != card && updated.exerciseDebts.isEmpty() &&
            updated.status == CardStatus.LEARNING && updated.cycleCorrect >= config.correctAnswersPerCycle)
            finishCycle(updated,now) else updated
    }
    /** Recognition mistakes cost one cycle credit, or end a learned card's timer. */
    fun answerMatchingError(card: ScheduledCard, now: Long): ScheduledCard = confusedChoiceResult(card, config, now)

    /** Changes a new or due review card into an active card. */
    fun beginCycle(card: ScheduledCard): ScheduledCard = when (card.status) {
        CardStatus.NEW -> card.copy(
            status = CardStatus.LEARNING,
            cycleCorrect = 0,
            cycleErrors = 0,
            learningOrigin = LearningOrigin.NEW,
            reviewFirstPending = false,
            consolidationStep = 0,
        )
        CardStatus.REVIEW_WAITING -> card.copy(
            status = CardStatus.LEARNING,
            cycleCorrect = config.reviewStartingCorrectAnswers,
            cycleErrors = 0,
            learningOrigin = LearningOrigin.REVIEW,
            reviewFirstPending = true,
            consolidationStep = if (card.cleanCycles >= 3 && card.practicePending) 1 else 0,
        )
        CardStatus.LEARNING, CardStatus.MASTERED -> card
    }

    /** Every successful completed cycle receives a timer, including consolidation. */
    fun answer(card: ScheduledCard, isCorrect: Boolean, now: Long, correctCredit: Int = 1): ScheduledCard {
        require(card.status == CardStatus.LEARNING) { "An answer can only be recorded for an active card" }
        require(correctCredit > 0) { "A correct answer must have positive credit" }
        val answered = if (isCorrect) {
            card.copy(
                totalPresentations = card.totalPresentations + 1,
                totalCorrect = card.totalCorrect + correctCredit,
                cycleCorrect = card.cycleCorrect + correctCredit,
                globalCorrectStreak = card.globalCorrectStreak + correctCredit,
            )
        } else {
            card.copy(
                totalPresentations = card.totalPresentations + 1,
                totalErrors = card.totalErrors + 1,
                cycleCorrect = 0,
                cycleErrors = card.cycleErrors + 1,
                globalCorrectStreak = 0,
                cleanCycles = 0,
                consolidationStep = 0,
                reviewIntervalMillis = if (card.reviewIntervalMillis > 0)
                    (card.reviewIntervalMillis / config.errorDivider).toLong().coerceIn(minOf(card.reviewIntervalMillis, config.minIntervalMillis), config.maxReviewIntervalMillis)
                else 0,
                nextReviewAt = 0,
                repeatLevel = (card.repeatLevel - 1).coerceAtLeast(0),
            )
        }
        return when {
            answered.cycleCorrect < config.correctAnswersPerCycle || answered.exerciseDebts.isNotEmpty() -> answered
            else -> finishCycle(answered, now)
        }
    }

    /** Stages guide individual selection; they never block ordinary cycle credit. */
    fun answerConsolidation(card: ScheduledCard, correct: Boolean, now: Long, practiceTask: Boolean,
        correctCredit: Int = 1): ScheduledCard {
        val nextStep = when {
            !correct -> 0
            card.consolidationStep == 1 -> 2
            card.consolidationStep == 2 && practiceTask -> 0
            else -> card.consolidationStep
        }
        return answer(card.copy(consolidationStep = nextStep), correct, now, correctCredit)
    }

    /**
     * Removes a card from learning and returns it to the end of the new-card
     * queue. Historical answer counters remain available for statistics, while
     * the learning-cycle and review state starts over when the card is served
     * again.
     */
    fun returnToNewQueue(card: ScheduledCard, now: Long): ScheduledCard = card.copy(
        status = CardStatus.NEW,
        repeatLevel = 0,
        cycleCorrect = 0,
        cycleErrors = 0,
        globalCorrectStreak = 0,
        reviewIntervalMillis = 0,
        nextReviewAt = 0,
        successfulReviewCycles = 0,
        enqueuedAt = now,
        learningOrigin = LearningOrigin.NONE,
        reviewFirstPending = false,
        cleanCycles = 0,
        consolidationStep = 0,
        exerciseDebts = emptyList(),
    )

    /** Schedules a manually mastered card for a future review at [intervalMillis]. */
    fun scheduleManualReview(card: ScheduledCard, intervalMillis: Long, now: Long): ScheduledCard {
        require(intervalMillis > 0)
        return card.copy(
            status = CardStatus.REVIEW_WAITING,
            // A manually deferred card is treated as well learned, so it does
            // not outrank weaker cards when it becomes due.
            repeatLevel = config.queueLevels,
            cycleCorrect = 0,
            cycleErrors = 0,
            globalCorrectStreak = 0,
            reviewIntervalMillis = intervalMillis.coerceAtMost(config.maxReviewIntervalMillis),
            nextReviewAt = now + intervalMillis.coerceAtMost(config.maxReviewIntervalMillis),
            enqueuedAt = now,
            learningOrigin = LearningOrigin.NONE,
            reviewFirstPending = false,
            cleanCycles = 0,
            consolidationStep = 0,
            exerciseDebts = emptyList(),
        )
    }

    /**
     * Selects up to [workingStackSize] cards. Existing active cards are retained;
     * the remaining places target the configured share of new cards, then use any
     * available category so an otherwise empty session can still continue.
     */
    fun buildWorkingStack(
        cards: List<ScheduledCard>,
        now: Long,
        newCardPriority: Map<Long, Int> = emptyMap(),
        reviewCardPriority: Map<Long, Int> = emptyMap(),
        conflicts: (ScheduledCard, ScheduledCard) -> Boolean = { _, _ -> false },
        currentActiveIds: Set<Long>? = null,
        newDictionaryRanks: Map<Long, Int> = emptyMap(),
    ): List<ScheduledCard> {
        val result = mutableListOf<ScheduledCard>()
        val eligible = cards.filter { it.difficultUntil <= now }.map { resumeDifficultCard(it, now) }
        eligible.filter { it.status == CardStatus.LEARNING && (currentActiveIds==null || it.cardId in currentActiveIds) }.sortedBy { it.cardId }.forEach { card ->
            if (result.size < config.workingStackSize && result.none { existing -> conflicts(card, existing) }) result += card
        }
        val used = result.mapTo(mutableSetOf()) { it.cardId }
        val targetStudy = ceil(config.workingStackSize * config.studyShare).toInt()
        val targetReview = config.workingStackSize - targetStudy
        // Older installations have active cards created before learningOrigin
        // existed. They intentionally do not count towards either quota: the
        // next free place restores the configured balance instead of preserving
        // the historical skew indefinitely.
        fun isReview(card: ScheduledCard)=card.learningOrigin==LearningOrigin.REVIEW ||
            card.learningOrigin==LearningOrigin.NONE && (card.reviewIntervalMillis>0 || card.successfulReviewCycles>0)
        val activeNew = result.count { if(currentActiveIds==null) it.learningOrigin==LearningOrigin.NEW else !isReview(it) }
        val activeReviews = result.count { if(currentActiveIds==null) it.learningOrigin==LearningOrigin.REVIEW else isReview(it) }
        val pending=if(currentActiveIds==null) emptyList() else eligible.filter { it.status==CardStatus.LEARNING && it.cardId !in used }

        fun take(candidates: List<ScheduledCard>, count: Int) {
            var taken = 0
            candidates.forEach { candidate ->
                if (taken >= count) return@forEach
                if (candidate.cardId !in used && result.none { existing -> conflicts(candidate, existing) }) {
                    result += beginCycle(candidate)
                    used += candidate.cardId
                    taken += 1
                }
            }
        }

        val returning = cards.filter { it.difficultUntil in 1..now }.sortedBy { it.difficultUntil }.map { resumeDifficultCard(it,now) }
        take(returning, config.workingStackSize - result.size)
        val newCards = (eligible.filter { it.status == CardStatus.NEW }+pending.filterNot(::isReview)).sortedWith(
            // Normal curriculum cards keep their HSK/frequency ordering. Cards
            // explicitly returned from an exercise receive a timestamp and are
            // deliberately served only after all ordinary new cards.
            compareBy<ScheduledCard> { newDictionaryRanks[it.cardId] ?: Int.MAX_VALUE }
                .thenBy { if (it.enqueuedAt == 0L) 0 else 1 }
                .thenBy { if (it.enqueuedAt == 0L) newCardPriority[it.cardId] ?: Int.MAX_VALUE else Int.MAX_VALUE }
                .thenBy { it.enqueuedAt }
                .thenBy { it.cardId },
        )
        val dueReviews = eligible.filter { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }+pending.filter(::isReview)
        val orderedReviews by lazy { selectReviews(dueReviews,dueReviews.size,reviewCardPriority) }
        fun takeReviews(count: Int) {
            if(count>0) take(orderedReviews,count)
        }
        take(newCards, minOf(config.workingStackSize - result.size, max(0, targetStudy - activeNew)))
        takeReviews(minOf(config.workingStackSize - result.size, max(0, targetReview - activeReviews)))
        take(newCards, config.workingStackSize - result.size)
        takeReviews(config.workingStackSize - result.size)
        return result
    }

    /** Retain the current stack, then fill vacancies in local review, shared review, local new, shared new order. */
    fun buildLocalWorkingStack(
        cards: Collection<ScheduledCard>,
        localCardIds: Set<Long>,
        now: Long,
        currentActiveIds: Set<Long> = emptySet(),
        newCardPriority: Map<Long, Int> = emptyMap(),
        dictionaryRanks: Map<Long, Int> = emptyMap(),
    ): List<ScheduledCard> {
        val retained = cards.distinctBy { it.cardId }.filter {
            it.status == CardStatus.LEARNING && it.difficultUntil <= now &&
                (it.cardId in currentActiveIds || it.cardId in localCardIds)
        }.sortedWith(compareBy<ScheduledCard> { it.cardId !in localCardIds }.thenBy { it.cardId })
            .take(config.workingStackSize)
        val retainedIds = retained.mapTo(hashSetOf()) { it.cardId }
        val vacancies = config.workingStackSize - retained.size
        if (vacancies == 0) return retained.map { resumeDifficultCard(it, now) }
        val next = localAdmissionOrder(cards, localCardIds, dictionaryRanks, now, newCardPriority, retainedIds)
        return (retained + next.take(vacancies)).map { beginCycle(resumeDifficultCard(it, now)) }
    }

    internal fun localAdmissionOrder(cards: Collection<ScheduledCard>, localIds: Set<Long>,
        dictionaryRanks: Map<Long, Int>, now: Long, newCardPriority: Map<Long, Int> = emptyMap(),
        excludedIds: Set<Long> = emptySet()): List<ScheduledCard> {
        fun rank(id: Long) = if (id in localIds) -1 else dictionaryRanks.getValue(id)
        val eligible = cards.distinctBy { it.cardId }.filter {
            it.cardId !in excludedIds && it.difficultUntil <= now &&
                (it.cardId in localIds || it.cardId in dictionaryRanks)
        }
        val reviews = eligible.filter {
            it.status == CardStatus.LEARNING || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now
        }
        val fresh = eligible.filter { it.status == CardStatus.NEW }.sortedWith(
            compareBy<ScheduledCard> { rank(it.cardId) }.thenBy { it.enqueuedAt != 0L }
                .thenBy { if (it.enqueuedAt == 0L) newCardPriority[it.cardId] ?: Int.MAX_VALUE else Int.MAX_VALUE }
                .thenBy { it.enqueuedAt }.thenBy { it.cardId })
        return selectReviews(reviews, reviews.size, reviews.associate { it.cardId to rank(it.cardId) }) + fresh
    }

    /** One shuffled round: every active card is shown no more than once. */
    fun nextRound(activeCardIds: List<Long>, previousCardId: Long?, random: Random): List<Long> {
        val round = activeCardIds.distinct().shuffled(random).toMutableList()
        if (round.size > 1 && round.first() == previousCardId) {
            round += round.removeAt(0)
        }
        return round
    }

    private fun finishCycle(card: ScheduledCard, now: Long): ScheduledCard {
        val firstCycle = card.reviewIntervalMillis <= 0L
        val errorFree = card.cycleErrors == 0
        val level = if (errorFree) {
            if (firstCycle) 1 else minOf(card.repeatLevel + 1, config.queueLevels)
        } else if (firstCycle) 1 else card.repeatLevel.coerceAtLeast(1)
        val interval = when {
            firstCycle -> config.initialIntervalMillis
            errorFree -> (card.reviewIntervalMillis * config.intervalMultiplier).toLong()
            else -> card.reviewIntervalMillis
        }.coerceIn(1,config.maxReviewIntervalMillis)
        return card.copy(
            status = CardStatus.REVIEW_WAITING,
            repeatLevel = level,
            cycleCorrect = 0,
            cycleErrors = 0,
            reviewIntervalMillis = interval,
            nextReviewAt = now + interval,
            successfulReviewCycles = card.successfulReviewCycles + if (errorFree) 1 else 0,
            enqueuedAt = now,
            learningOrigin = LearningOrigin.NONE,
            cleanCycles = if (errorFree) card.cleanCycles + 1 else 1,
            consolidationStep = 0,
        )
    }

    /** Smooth weighted round-robin: Q1 gets the highest priority without starving Qm. */
    private fun selectReviews(reviews: List<ScheduledCard>, limit: Int, priorities: Map<Long, Int>): List<ScheduledCard> {
        // A caller can keep a dictionary's due reviews ahead of the shared
        // queue. Within each priority group the normal weighted queue order is
        // retained, so weaker review levels still get their usual preference.
        return reviews.groupBy { priorities[it.cardId] ?: Int.MAX_VALUE }
            .toSortedMap()
            .values
            .fold(mutableListOf()) { selected, group ->
                if (selected.size < limit) selected += selectReviewsWithin(group, limit - selected.size)
                selected
            }
    }

    /** Read-only order for browsing, with the same weights and FIFO as stack selection. */
    internal fun reviewQueueOrder(reviews: List<ScheduledCard>): List<ScheduledCard> =
        selectReviewsWithin(reviews, reviews.size)

    private fun selectReviewsWithin(reviews: List<ScheduledCard>, limit: Int): List<ScheduledCard> {
        val buckets = (1..config.queueLevels).associateWith { level ->
            ArrayDeque(reviews.filter { it.repeatLevel.coerceIn(1,config.queueLevels) == level }.sortedWith(compareBy<ScheduledCard> { it.enqueuedAt }.thenBy { it.cardId }))
        }.toMutableMap()
        val scores = IntArray(config.queueLevels + 1)
        val result = mutableListOf<ScheduledCard>()
        while (result.size < limit) {
            val available = (1..config.queueLevels).filter { buckets[it].orEmpty().isNotEmpty() }
            if (available.isEmpty()) break
            val totalWeight = available.sumOf { config.queueLevels - it + 1 }
            available.forEach { scores[it] += config.queueLevels - it + 1 }
            val level = available.maxBy { scores[it] }
            scores[level] -= totalWeight
            result += buckets.getValue(level).removeFirst()
        }
        return result
    }
}

internal fun resumeDifficultCard(card: ScheduledCard, now: Long): ScheduledCard =
    if (card.difficultUntil in 1..now) card.copy(difficultUntil=0, repairPending=false, cycleErrors=0,
        cycleCorrect=0, globalCorrectStreak=0, exerciseDebts=emptyList(), enqueuedAt=now, consolidationStep=0) else card
