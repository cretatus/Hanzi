package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

private const val KEY = "debt-scenarios-v1"
internal const val DEBT_SCENARIO_SETTINGS_KEY = "study:debt-scenarios-v1"

internal fun decodeDebtScenarios(raw: String?): DebtScenarios = DebtScenarios(
    raw.orEmpty().split(';').mapNotNull { item ->
        val fields = item.split(':')
        if (fields.size !in 3..4) null else runCatching {
            DebtScenario(fields[0].toLong(), debtExercise(ExerciseType.valueOf(fields[1])), DebtStage.valueOf(fields[2]), fields.getOrNull(3)?.toLongOrNull() ?: 0)
        }.getOrNull()
    }.distinctBy { it.cardId to it.type }
)

internal fun encodeDebtScenarios(value: DebtScenarios): String =
    value.entries.joinToString(";") { "${it.cardId}:${it.type.name}:${it.stage.name}:${it.failedAt}" }

internal fun HanziDatabase.debtDelayMinutes(): Int = (studyValue("debt-delay-minutes")?.toIntOrNull() ?: 10).coerceIn(0, 60)

internal fun HanziDatabase.debtReady(scenario: DebtScenario, now: Long): Boolean =
    scenario.delayElapsed(now, debtDelayMinutes() * 60_000L)

internal fun HanziDatabase.readyDebtTypes(state: ScheduledCard, now: Long): List<ExerciseType> =
    state.readyDebtTypes(loadDebtScenarios().entries, now, debtDelayMinutes() * 60_000L)

internal fun HanziDatabase.planPostMatchDebts(priorityIds: List<Long>, languageCode: String, now: Long,
    supports: (HanziCard, ExerciseType) -> Boolean): List<Long> {
    val scenarios = loadDebtScenarios().entries
    val order = (priorityIds + scenarios.map { it.cardId } + readTrainingReviewList(false).map { it.cardId }).distinct()
    val states = getScheduledCardsByIds(order).associateBy { it.cardId }
    val cards = getCardsByIds(order, languageCode).associateBy { it.id }
    return postMatchDebtCardIds(order, states, scenarios, now, debtDelayMinutes() * 60_000L) { id, type ->
        cards[id]?.let { supports(it, type) } == true
    }
}

internal fun HanziDatabase.debtCanClose(cardId: Long, type: ExerciseType, now: Long): Boolean =
    loadDebtScenarios().entries.none { it.cardId == cardId && it.type == debtExercise(type) && !debtReady(it, now) }

internal fun HanziDatabase.completeReadyDebt(scheduler: CardScheduler, card: ScheduledCard, type: ExerciseType, now: Long): ScheduledCard =
    if (type in card.exerciseDebts && debtCanClose(card.cardId, type, now)) scheduler.completeExerciseDebt(card, type, now) else card

internal fun HanziDatabase.loadDebtScenarios(): DebtScenarios = decodeDebtScenarios(studyValue(KEY)).let { scenarios ->
    scenarios.copy(entries = scenarios.entries.map {
        if (it.stage == DebtStage.GUIDED && it.failedAt == 0L) it.copy(stage = DebtStage.REPAIR) else it
    })
}

internal fun HanziDatabase.saveDebtScenarios(value: DebtScenarios) = saveStudyValue(KEY,
    encodeDebtScenarios(value).takeIf { it.isNotEmpty() })

internal fun remapDebtScenarios(raw: String, mapId: (Long) -> Long?): String = encodeDebtScenarios(
    DebtScenarios(decodeDebtScenarios(raw).entries.mapNotNull { item -> mapId(item.cardId)?.let { item.copy(cardId=it) } }
        .distinctBy { it.cardId to it.type }))

internal fun HanziDatabase.debtScenarioHead(active: Collection<Long>): DebtScenario? = loadDebtScenarios().head(active)

private fun debtPhraseKey(card: HanziCard, type: ExerciseType) = "debt-phrase:${type.name}:"+rotationAnchorKey(card)

internal fun HanziDatabase.recordDebtPhrase(card: HanziCard, type: ExerciseType, phraseContent: String) {
    if (type != debtExercise(type)) return
    saveStudyValue(debtPhraseKey(card,type),phraseContentKey(phraseContent))
}

internal fun HanziDatabase.debtPhraseContentKey(card: HanziCard, type: ExerciseType): String? = studyValue(debtPhraseKey(card,type))

/** Forgetting a debt is not an answer: do not change interval or answer statistics. */
internal fun HanziDatabase.forgetExerciseDebt(card: HanziCard, type: ExerciseType): ScheduledCard = withAnswerTransaction {
    val state = getScheduledCardsByIds(listOf(card.id)).single()
    val updated = state.forgetExerciseDebt(type)
    saveScheduledCards(listOf(updated))
    saveStudyValue(debtPhraseKey(card,type),null)
    updated
}

internal fun HanziDatabase.recordDebtScenarioSuccess(cardId: Long) = recordDebtScenarioSuccess(setOf(cardId))

internal fun HanziDatabase.recordDebtScenarioSuccess(cardIds: Set<Long>) {
    val before = loadDebtScenarios()
    val advanced = before.success(cardIds, before.entries.map { it.cardId })
    val after = advanced.copy(entries = advanced.entries.map { scenario ->
        if (scenario.stage == DebtStage.GUIDED && scenario !in before.entries)
            scenario.copy(stage = DebtStage.REPAIR) else scenario
    })
    if (after != before) saveDebtScenarios(after)
}
