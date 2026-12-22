package ru.kuzmin.hanzi.data

/** Extra browses every physical card, independently of dictionary membership and curriculum flags. */
internal fun HanziDatabase.withGlobalExtraStats(sets: List<CardSet>): List<CardSet> {
    if(sets.none { it.name=="Extra" }) return sets
    val now=consolidationNow().toString()
    return readableDatabase.rawQuery("""SELECT COUNT(*),
        COALESCE(SUM(p.correct_answers),0),COALESCE(SUM(p.wrong_answers),0),
        COALESCE(SUM(CASE WHEN s.status='MASTERED' OR s.status='REVIEW_WAITING' AND s.next_review_at>?
            THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN s.status='LEARNING' OR s.status='REVIEW_WAITING' AND s.next_review_at<=?
            THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN s.status='REVIEW_WAITING' AND s.next_review_at>? THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN s.status!='NEW' OR s.total_presentations>0 OR s.enqueued_at>0 THEN 1 ELSE 0 END),0),
        COALESCE(SUM(CASE WHEN s.card_id IS NULL OR (s.status='NEW' AND s.total_presentations=0
            AND s.enqueued_at=0 AND s.learning_origin='NONE') THEN 1 ELSE 0 END),0)
        FROM cards c LEFT JOIN card_scheduler s ON s.card_id=c.id LEFT JOIN card_progress p ON p.card_id=c.id""",
        arrayOf(now,now,now)).use { c ->
        c.moveToFirst()
        sets.map { set -> if(set.name!="Extra") set else set.copy(cardCount=c.getInt(0),
            correctAnswers=c.getInt(1),wrongAnswers=c.getInt(2),learnedCards=c.getInt(3),trainingCards=c.getInt(4),
            waitingCards=c.getInt(5),introducedCards=c.getInt(6),unintroducedCards=c.getInt(7)) }
    }
}
