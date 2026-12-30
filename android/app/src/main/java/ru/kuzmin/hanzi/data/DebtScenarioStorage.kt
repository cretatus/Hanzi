package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

private const val KEY = "debt-scenarios-v1"
internal const val DEBT_SCENARIO_SETTINGS_KEY = "study:debt-scenarios-v1"

internal fun decodeDebtScenarios(raw: String?): DebtScenarios = DebtScenarios(
    raw.orEmpty().split(';').mapNotNull { item ->
        val fields = item.split(':')
        if (fields.size != 3) null else runCatching {
            DebtScenario(fields[0].toLong(), debtExercise(ExerciseType.valueOf(fields[1])), DebtStage.valueOf(fields[2]))
        }.getOrNull()
    }.distinctBy { it.cardId to it.type }
)

internal fun encodeDebtScenarios(value: DebtScenarios): String =
    value.entries.joinToString(";") { "${it.cardId}:${it.type.name}:${it.stage.name}" }

internal fun HanziDatabase.loadDebtScenarios(): DebtScenarios = decodeDebtScenarios(studyValue(KEY))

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
    val after = before.success(cardIds, before.entries.map { it.cardId })
    if (after != before) saveDebtScenarios(after)
}
