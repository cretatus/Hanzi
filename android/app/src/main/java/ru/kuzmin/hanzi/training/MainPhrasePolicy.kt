package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.DictionaryPhrase

/** Apply the main-training option to the current card, not to the phrase as a whole. */
internal fun filterMainTrainingPhrases(phrases: List<DictionaryPhrase>, cardId: Long?, local: Boolean,
    includeUserPhrases: Boolean, userCardsOutsideHsk: Set<Long>, bundledSetIds: Set<Long>): List<DictionaryPhrase> =
    if (local || includeUserPhrases || (cardId != null && cardId in userCardsOutsideHsk)) phrases
    else phrases.filter { it.setId in bundledSetIds }
