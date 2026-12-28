package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*

internal fun HanziDatabase.keyboardWordEligible(cardId: Long): Boolean =
    cardId in getPreviouslyLearnedCardIds(listOf(cardId))

/** Use content identity rather than a database ID so rotation survives backup import. */
internal fun HanziDatabase.lastPhraseExerciseWasKeyboard(phrase: DictionaryPhrase): Boolean =
    studyValue("keyboard-phrase-last:" + phraseContentKey(phrase.content)) == "1"

internal fun HanziDatabase.recordPhraseKeyboardRotation(phrase: DictionaryPhrase, keyboard: Boolean) {
    saveStudyValue("keyboard-phrase-last:" + phraseContentKey(phrase.content), if (keyboard) "1" else null)
}

internal fun HanziDatabase.getKeyboardPhraseLevels(): Map<Long,Int> = readableDatabase.rawQuery("""
    SELECT phrase_id,keyboard_gap_count FROM phrase_order_progress WHERE full_assembly_last_success_at>0 OR full_assembly_correct=1
""".trimIndent(),null).use { c -> buildMap { while(c.moveToNext()) put(c.getLong(0), c.getInt(1).coerceAtLeast(1)) } }

internal fun HanziDatabase.recordKeyboardPhraseAnswer(phraseId: Long, used: Int, total: Int, correct: Boolean) {
    writableDatabase.execSQL("UPDATE phrase_order_progress SET keyboard_gap_count=? WHERE phrase_id=?",
        arrayOf<Any>(nextKeyboardGapCount(used,total,correct),phraseId))
}

internal fun HanziDatabase.recordKeyboardAssemblySuccess(phraseId: Long, now: Long) {
    if (phraseId == 0L) return
    writableDatabase.execSQL("INSERT INTO phrase_order_progress(phrase_id,correct_streak,full_assembly_correct,difficulty_level,full_assembly_last_success_at) VALUES(?,0,1,0,?) ON CONFLICT(phrase_id) DO UPDATE SET full_assembly_last_success_at=MAX(full_assembly_last_success_at,excluded.full_assembly_last_success_at)", arrayOf(phraseId,now))
}
