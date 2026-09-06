package ru.kuzmin.hanzi.training

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.pow
import kotlin.random.Random

/** Persistent state of one card used by the first version of the scheduler. */
enum class CardStatus { NEW, LEARNING, REVIEW_WAITING, MASTERED }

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
    val masteredIntervalMillis: Long = 90L * 24 * 60 * 60 * 1000,
) {
    init {
        require(workingStackSize > 0)
        require(studyShare in 0.0..1.0)
        require(correctAnswersPerCycle > 0)
        require(queueLevels > 0)
        require(initialIntervalMillis > 0 && minIntervalMillis > 0)
        require(intervalMultiplier >= 1.0 && errorDivider >= 1.0)
    }
}

/**
 * Pure scheduler: it knows nothing about Compose, SQLite or a particular language.
 * The caller persists the returned card states after every answer.
 */
class CardScheduler(private val config: SchedulerConfig = SchedulerConfig()) {
    /** Changes a new or due review card into an active card. */
    fun beginCycle(card: ScheduledCard): ScheduledCard = when (card.status) {
        CardStatus.NEW -> card.copy(
            status = CardStatus.LEARNING,
            cycleCorrect = 0,
            cycleErrors = 0,
            learningOrigin = LearningOrigin.NEW,
        )
        CardStatus.REVIEW_WAITING -> card.copy(
            status = CardStatus.LEARNING,
            cycleCorrect = 0,
            cycleErrors = 0,
            learningOrigin = LearningOrigin.REVIEW,
        )
        CardStatus.LEARNING, CardStatus.MASTERED -> card
    }

    /** Applies one answer. A completed cycle is returned to a queue or marked mastered. */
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
            )
        }
        return if (answered.cycleCorrect < config.correctAnswersPerCycle) answered else finishCycle(answered, now)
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
            reviewIntervalMillis = intervalMillis,
            nextReviewAt = now + intervalMillis,
            enqueuedAt = now,
            learningOrigin = LearningOrigin.NONE,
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
    ): List<ScheduledCard> {
        val result = mutableListOf<ScheduledCard>()
        cards.filter { it.status == CardStatus.LEARNING }.sortedBy { it.cardId }.forEach { card ->
            if (result.size < config.workingStackSize && result.none { existing -> conflicts(card, existing) }) result += card
        }
        val used = result.mapTo(mutableSetOf()) { it.cardId }
        val targetStudy = ceil(config.workingStackSize * config.studyShare).toInt()
        val targetReview = config.workingStackSize - targetStudy
        // Older installations have active cards created before learningOrigin
        // existed. They intentionally do not count towards either quota: the
        // next free place restores the configured balance instead of preserving
        // the historical skew indefinitely.
        val activeNew = result.count { it.learningOrigin == LearningOrigin.NEW }
        val activeReviews = result.count { it.learningOrigin == LearningOrigin.REVIEW }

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

        val newCards = cards.filter { it.status == CardStatus.NEW }.sortedWith(
            // Normal curriculum cards keep their HSK/frequency ordering. Cards
            // explicitly returned from an exercise receive a timestamp and are
            // deliberately served only after all ordinary new cards.
            compareBy<ScheduledCard> { if (it.enqueuedAt == 0L) 0 else 1 }
                .thenBy { if (it.enqueuedAt == 0L) newCardPriority[it.cardId] ?: Int.MAX_VALUE else Int.MAX_VALUE }
                .thenBy { it.enqueuedAt }
                .thenBy { it.cardId },
        )
        val dueReviews = cards.filter { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }
        take(newCards, minOf(config.workingStackSize - result.size, max(0, targetStudy - activeNew)))
        take(selectReviews(dueReviews, config.workingStackSize, reviewCardPriority), minOf(config.workingStackSize - result.size, max(0, targetReview - activeReviews)))
        take(newCards, config.workingStackSize - result.size)
        take(selectReviews(dueReviews, config.workingStackSize, reviewCardPriority), config.workingStackSize - result.size)
        return result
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
        val firstCycle = card.reviewIntervalMillis == 0L && card.successfulReviewCycles == 0
        val errorFree = card.cycleErrors == 0
        val level = if (errorFree) {
            if (firstCycle) 1 else minOf(card.repeatLevel + 1, config.queueLevels)
        } else 1
        val interval = when {
            firstCycle -> config.initialIntervalMillis
            errorFree -> (card.reviewIntervalMillis * config.intervalMultiplier).toLong()
            else -> max(
                config.minIntervalMillis,
                (card.reviewIntervalMillis / config.errorDivider.pow(card.cycleErrors.toDouble())).toLong(),
            )
        }
        val mastered = !firstCycle && errorFree && level == config.queueLevels &&
            card.reviewIntervalMillis >= config.masteredIntervalMillis
        return card.copy(
            status = if (mastered) CardStatus.MASTERED else CardStatus.REVIEW_WAITING,
            repeatLevel = level,
            cycleCorrect = 0,
            cycleErrors = 0,
            reviewIntervalMillis = interval,
            nextReviewAt = if (mastered) 0 else now + interval,
            successfulReviewCycles = card.successfulReviewCycles + if (errorFree) 1 else 0,
            enqueuedAt = now,
            learningOrigin = LearningOrigin.NONE,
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

    private fun selectReviewsWithin(reviews: List<ScheduledCard>, limit: Int): List<ScheduledCard> {
        val buckets = (1..config.queueLevels).associateWith { level ->
            reviews.filter { it.repeatLevel == level }.sortedWith(compareBy<ScheduledCard> { it.enqueuedAt }.thenBy { it.cardId }).toMutableList()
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
            result += buckets.getValue(level).removeAt(0)
        }
        return result
    }
}
