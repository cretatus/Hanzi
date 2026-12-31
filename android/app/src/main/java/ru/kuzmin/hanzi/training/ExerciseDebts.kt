package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

/** Matching is repaired by demonstrating the corresponding individual skill. */
internal fun debtExercise(type: ExerciseType): ExerciseType = when (type) {
    ExerciseType.WORD_MATCH -> ExerciseType.HANZI_TO_TRANSLATION
    ExerciseType.SENTENCE_STEPS -> ExerciseType.HANZI_TO_TRANSLATION
    ExerciseType.WORD_PINYIN_MATCH -> ExerciseType.HANZI_TO_PINYIN
    else -> type
}

internal fun ScheduledCard.withExerciseFailure(type: ExerciseType): ScheduledCard {
    val debt = debtExercise(type)
    return copy(exerciseDebts = exerciseDebts.filterNot { it == debt } + debt)
}

internal fun ScheduledCard.forgetExerciseDebt(type: ExerciseType): ScheduledCard =
    if (type !in exerciseDebts) this else copy(cycleCorrect=0, globalCorrectStreak=0,
        exerciseDebts=exerciseDebts.filterNot { it == type })

internal fun ScheduledCard.readyExerciseDebt(config: SchedulerConfig): ExerciseType? =
    exerciseDebts.firstOrNull().takeIf {
        status == CardStatus.LEARNING && cycleCorrect >= (config.correctAnswersPerCycle - 2).coerceAtLeast(0)
    }

internal fun encodeExerciseDebts(debts: List<ExerciseType>): String = debts.distinct().joinToString(",") { it.name }

internal fun decodeExerciseDebts(raw: String?): List<ExerciseType> =
    raw.orEmpty().split(',').mapNotNull { name -> ExerciseType.entries.firstOrNull { it.name == name } }.map(::debtExercise).distinct()

internal fun ScheduledCard.cycleCounterLabel(count: Int): String =
    if (exerciseDebts.isEmpty()) count.toString() else "$count (${exerciseDebts.size})"

internal enum class DebtStage { CARD_SUCCESS, OTHER_BEFORE_GUIDED, GUIDED, OTHER_AFTER_GUIDED, REPAIR }

internal data class DebtScenario(val cardId: Long, val type: ExerciseType, val stage: DebtStage = DebtStage.CARD_SUCCESS, val failedAt: Long = 0)

internal fun DebtScenario.delayElapsed(now: Long, delayMillis: Long): Boolean =
    failedAt == 0L || now - failedAt >= delayMillis

internal fun ScheduledCard.readyDebtTypes(scenarios: Collection<DebtScenario>, now: Long, delayMillis: Long): List<ExerciseType> {
    if (status != CardStatus.LEARNING || difficultUntil != 0L) return emptyList()
    val waiting = scenarios.asSequence()
        .filter { it.cardId == cardId && !it.delayElapsed(now, delayMillis) }
        .map { it.type }.toSet()
    return exerciseDebts.filterNot { it in waiting }
}

internal fun postMatchDebtCardIds(order: List<Long>, states: Map<Long, ScheduledCard>, scenarios: List<DebtScenario>,
    now: Long, delayMillis: Long, supports: (Long, ExerciseType) -> Boolean): List<Long> {
    val byCard = scenarios.groupBy { it.cardId }
    return order.asSequence().distinct().filter { id ->
        states[id]?.readyDebtTypes(byCard[id].orEmpty(), now, delayMillis)?.any { supports(id, it) } == true
    }.take(3).toList()
}

internal data class DebtScenarios(val entries: List<DebtScenario> = emptyList()) {
    fun head(active: Collection<Long>) = entries.firstOrNull { it.cardId in active }
    fun ready(active: Collection<Long>, stage: DebtStage) = entries.asSequence()
        .filter { it.cardId in active }.distinctBy { it.cardId }.firstOrNull { it.stage == stage }

    fun sync(card: ScheduledCard, failed: Boolean, guidedAfterError: Boolean? = null, failedAt: Long = 0): DebtScenarios {
        val debts = if (card.difficultUntil > 0) emptyList() else card.exerciseDebts
        var next = entries.filter { it.cardId != card.cardId || it.type in debts }
        debts.forEach { type ->
            if (next.none { it.cardId == card.cardId && it.type == type }) next += DebtScenario(card.cardId, type)
        }
        if (failed && debts.isNotEmpty()) {
            val type = debts.last()
            next = next.filterNot { it.cardId == card.cardId && it.type == type }
            val stage = when (guidedAfterError) { true -> DebtStage.GUIDED; false -> DebtStage.REPAIR; null -> DebtStage.CARD_SUCCESS }
            val at = if (guidedAfterError == null) next.size else
                next.indexOfFirst { it.cardId == card.cardId }.let { if (it < 0) next.size else it }
            next = next.toMutableList().apply { add(at,DebtScenario(card.cardId,type,stage,failedAt)) }
        }
        return copy(entries = next)
    }

    fun success(cardId: Long, active: Collection<Long>): DebtScenarios = success(setOf(cardId),active)

    /** A complete exercise is one event, even when it verifies multiple words. */
    fun success(cardIds: Set<Long>, active: Collection<Long>): DebtScenarios {
        val activeIds = active.toSet()
        val firstByCard = entries.filter { it.cardId in activeIds }.distinctBy { it.cardId }.toSet()
        return copy(entries = entries.map { scenario ->
            if (scenario !in firstByCard) scenario else scenario.copy(stage = when {
                scenario.stage == DebtStage.CARD_SUCCESS && scenario.cardId in cardIds -> DebtStage.OTHER_BEFORE_GUIDED
                scenario.stage == DebtStage.OTHER_BEFORE_GUIDED && cardIds.any { it != scenario.cardId } -> DebtStage.GUIDED
                scenario.stage == DebtStage.OTHER_AFTER_GUIDED && cardIds.any { it != scenario.cardId } -> DebtStage.REPAIR
                else -> scenario.stage
            })
        })
    }

    fun guided(cardId: Long, active: Collection<Long>, immediateRepair: Boolean = false): DebtScenarios {
        val first = entries.firstOrNull { it.cardId == cardId && it.cardId in active }
            ?.takeIf { it.stage == DebtStage.GUIDED } ?: return this
        return copy(entries = entries.map { if (it == first) it.copy(stage = if (immediateRepair) DebtStage.REPAIR else DebtStage.OTHER_AFTER_GUIDED) else it })
    }
}

internal fun groupedDebtEvent(type: ExerciseType): Boolean = type.descriptor.contextual ||
    type.descriptor.form == ExerciseForm.MATCHING || type == ExerciseType.KEYBOARD_PHRASE

internal fun useSequentialListening(soundEnabled: Boolean, speechAvailable: Boolean, selected: Boolean): Boolean =
    soundEnabled && speechAvailable && selected

/** Prefer practice of the actual skill that caused the debt. */
internal fun guidedPracticePreference(debt: ExerciseType): List<ExerciseType> {
    val preferred = when (debt) {
        ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TONE_GRID, ExerciseType.KEYBOARD_PINYIN,
        ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_PINYIN -> listOf(ExerciseType.HANZI_TO_TONE_GRID)
        ExerciseType.WRITE_HANZI, ExerciseType.SENTENCE_WRITING -> listOf(ExerciseType.WRITE_HANZI,ExerciseType.HANZI_COMPONENTS)
        ExerciseType.HANZI_COMPONENTS -> listOf(ExerciseType.HANZI_COMPONENTS,ExerciseType.WRITE_HANZI)
        ExerciseType.WORD_ASSEMBLY, ExerciseType.KEYBOARD_HANZI, ExerciseType.TRANSLATION_TO_HANZI,
        ExerciseType.PINYIN_TO_HANZI, ExerciseType.AUDIO_TO_HANZI -> listOf(ExerciseType.WORD_ASSEMBLY,ExerciseType.WRITE_HANZI,ExerciseType.HANZI_COMPONENTS)
        else -> listOf(ExerciseType.SENTENCE_ORDER)
    }
    return (preferred+listOf(ExerciseType.SENTENCE_ORDER,ExerciseType.HANZI_TO_TONE_GRID,ExerciseType.WORD_ASSEMBLY,ExerciseType.WRITE_HANZI,ExerciseType.HANZI_COMPONENTS)).distinct()
}

/** A priority is earned once per threshold crossing or subsequent group success. */
internal class DebtPriorityQueue(private val required: Int) {
    private val pending = linkedMapOf<Long, Boolean>() // true after an unrelated exercise

    fun earned(before: ScheduledCard?, after: ScheduledCard?, group: Boolean) {
        if (before == null || after == null || after.status != CardStatus.LEARNING ||
            after.exerciseDebts.isEmpty() || after.cycleCorrect < required || after.cycleCorrect <= before.cycleCorrect) return
        if (group || before.cycleCorrect < required) pending.putIfAbsent(after.cardId, false)
    }

    fun finished(involved: Set<Long>) {
        pending.keys.toList().forEach { id -> pending[id] = id !in involved }
    }

    fun order(round: List<Long>, states: Map<Long, ScheduledCard>): List<Long> {
        pending.keys.toList().forEach { id ->
            if (states[id]?.let { it.status == CardStatus.LEARNING && it.exerciseDebts.isNotEmpty() } != true) pending.remove(id)
        }
        val ready = pending.entries.firstOrNull { it.value && it.key in round }?.key
        if (ready != null) return listOf(ready) + round.filterNot { it == ready }
        val other = round.filterNot { pending[it] == false }
        return if (other.isEmpty()) round else other + round.filter { pending[it] == false }
    }

    fun shown(id: Long, type: ExerciseType, state: ScheduledCard?) {
        if (pending[id] == true && state?.exerciseDebts?.contains(type) == true) pending.remove(id)
    }
}
