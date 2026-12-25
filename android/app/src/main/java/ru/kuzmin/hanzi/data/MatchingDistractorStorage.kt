package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

internal fun HanziDatabase.addMatchingDistractors(board: WordMatchingBoard, cards: List<HanziCard>,
    pinyinMode: Boolean, count: Int): WordMatchingBoard {
    if(board.leftLayout.isNotEmpty()) return board
    val requested = count.coerceIn(1,MAX_MATCHING_DISTRACTOR_PAIRS)
    val targetCount=matchingTargetPairCount(requested)
    val learned = mutableSetOf<Long>()
    val paused = mutableSetOf<Long>()
    readableDatabase.rawQuery("""
        SELECT card_id, status, difficult_until FROM card_scheduler
        WHERE difficult_until > 0 OR status = 'MASTERED'
           OR (status = 'REVIEW_WAITING' AND next_review_at > ?)
    """.trimIndent(), arrayOf(consolidationNow().toString())).use { cursor ->
        while(cursor.moveToNext()) {
            val id=cursor.getLong(0)
            if(cursor.getLong(2)>0) paused += id
            else learned += id
        }
    }
    if ((learned - board.wordOrder.toSet()).size < requested * 2) return board
    val language = getApplicationLanguage().code
    val decoys = matchingSelectionCards(getCardsByIds(learned,language).shuffled(),pinyinMode)
    fun build(pool: List<HanziCard>): WordMatchingBoard? {
        val choices=matchingSelectionCards(pool.distinctBy { it.id }.filter { it.id !in paused || it.id in board.wordOrder },pinyinMode)
        val base=fillWordMatchingBoard(board,choices,pairCount=targetCount) ?: return null
        val trueCards=choices.filter { it.id in base.wordOrder }
        return base.withDistractors(trueCards+decoys,requested).takeIf { it.leftOrder.size==WORD_MATCHING_PAIR_COUNT && it.distractorCount==requested }
    }
    build(cards)?.let { return it }
    if(board.wordOrder.size==targetCount) return board
    val settings = getTrainingSettings()
    val first = settings?.firstLearningHskLevel ?: 1
    val known = getKnownPhraseCards(first,emptySet(),language).shuffled()
    val preferred = cards + known
    build(preferred)?.let { return it }
    val fallback = getTrainingCards(first,language).shuffled()
    return build(preferred + fallback) ?: board
}
