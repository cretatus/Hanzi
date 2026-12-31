package ru.kuzmin.hanzi.data

import ru.kuzmin.hanzi.training.*
import ru.kuzmin.hanzi.keyboardPinyinUnits

internal fun HanziDatabase.keyboardWordEligible(cardId: Long): Boolean =
    cardId in getPreviouslyLearnedCardIds(listOf(cardId))

private fun keyboardWordKey(card: HanziCard, type: ExerciseType) =
    "keyboard-word:${type.name}:" + cardHanziKey(card.hanzi) + ":" + cardReadingKey(card.pinyin)

private fun HanziDatabase.keyboardUnits(card: HanziCard, type: ExerciseType): List<String> =
    if (type == ExerciseType.KEYBOARD_PINYIN) keyboardPinyinUnits(card,consolidationContext)
    else cardHanziKey(card.hanzi).codePoints().toArray().map { String(Character.toChars(it)) }

internal fun HanziDatabase.keyboardWordQuestion(card: HanziCard, type: ExerciseType): TrainingQuestion {
    val units = keyboardUnits(card,type).ifEmpty { listOf(if (type == ExerciseType.KEYBOARD_PINYIN) card.pinyin else card.hanzi) }
    val level = (studyValue(keyboardWordKey(card,type))?.toIntOrNull() ?: 1).coerceIn(1,units.size+1)
    val pinyin = type == ExerciseType.KEYBOARD_PINYIN
    val task = KeyboardWordTask(units,level,pinyin)
    val prompt = if (!pinyin) translationSense(card.translation) else if (!task.advanced) "${card.hanzi}\n${translationSense(card.translation)}"
        else listOf(card.hanzi,translationSense(card.translation)).random()
    val answer = if (pinyin) card.pinyin else cardHanziKey(card.hanzi)
    return TrainingQuestion(card,type,prompt,answer,emptyList(),keyboardWordTask=task)
}

internal fun HanziDatabase.recordKeyboardWordLevel(cardId: Long, type: ExerciseType, correct: Boolean) {
    val card = getCardsByIds(listOf(cardId)).firstOrNull() ?: return
    val key = keyboardWordKey(card,type)
    val count = keyboardUnits(card,type).size.coerceAtLeast(1)
    val before = (studyValue(key)?.toIntOrNull() ?: 1).coerceIn(1,count+1)
    saveStudyValue(key,nextKeyboardWordLevel(before,count,correct).toString())
}

/** Use content identity rather than a database ID so rotation survives backup import. */
internal fun HanziDatabase.lastPhraseExerciseWasKeyboard(phrase: DictionaryPhrase): Boolean =
    studyValue("keyboard-phrase-last:" + phraseContentKey(phrase.content)) == "1"

internal fun HanziDatabase.recordPhraseKeyboardRotation(phrase: DictionaryPhrase, keyboard: Boolean) {
    saveStudyValue("keyboard-phrase-last:" + phraseContentKey(phrase.content), if (keyboard) "1" else null)
}

internal fun HanziDatabase.getKeyboardPhraseLevels(): Map<Long,Int> = readableDatabase.rawQuery("""
    SELECT phrase_id,keyboard_gap_count FROM phrase_order_progress
    WHERE keyboard_gap_count > 1 OR full_assembly_last_success_at > 0 OR full_assembly_correct = 1
""".trimIndent(),null).use { c -> buildMap { while(c.moveToNext()) put(c.getLong(0), c.getInt(1).coerceAtLeast(1)) } }

internal fun HanziDatabase.recordKeyboardPhraseAnswer(phraseId: Long, used: Int, total: Int, correct: Boolean) {
    if (phraseId == 0L) return
    writableDatabase.execSQL("""
        INSERT INTO phrase_order_progress(phrase_id, keyboard_gap_count) VALUES (?, ?)
        ON CONFLICT(phrase_id) DO UPDATE SET keyboard_gap_count=excluded.keyboard_gap_count
    """.trimIndent(), arrayOf<Any>(phraseId, nextKeyboardGapCount(used,total,correct)))
}

internal fun HanziDatabase.recordKeyboardAssemblySuccess(phraseId: Long, now: Long) {
    if (phraseId == 0L) return
    writableDatabase.execSQL("INSERT INTO phrase_order_progress(phrase_id,correct_streak,full_assembly_correct,difficulty_level,full_assembly_last_success_at) VALUES(?,0,1,0,?) ON CONFLICT(phrase_id) DO UPDATE SET full_assembly_correct=1, full_assembly_last_success_at=MAX(full_assembly_last_success_at,excluded.full_assembly_last_success_at)", arrayOf(phraseId,now))
}
