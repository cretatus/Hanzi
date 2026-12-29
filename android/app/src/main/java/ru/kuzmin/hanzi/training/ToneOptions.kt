package ru.kuzmin.hanzi.training

import kotlin.random.Random

internal data class ToneSyllable(val plain: String, val correctTone: Int) {
    fun marked(tone: Int): String {
        if (tone == 0) return plain
        val index = plain.indexOf('a').takeIf { it >= 0 } ?: plain.indexOf('e').takeIf { it >= 0 }
            ?: plain.indexOf("ou").takeIf { it >= 0 } ?: plain.indexOfLast { it in "aeiouü" }
        return if (index >= 0) plain.replaceRange(index,index+1,renderTone(plain[index],tone)) else plain
    }
}

internal data class ToneSyllableProgress(val lastSeen: Long = 0, val successful: Boolean = false)

internal fun nextToneSyllable(history: List<ToneSyllableProgress>): Int? = history.indices
    .minWithOrNull(compareBy<Int> { history[it].successful }.thenBy { history[it].lastSeen }.thenBy { it })

internal fun toneCoverageComplete(history: List<ToneSyllableProgress>): Boolean =
    history.isNotEmpty() && history.all { it.successful }

internal fun singleToneOptions(syllables: List<ToneSyllable>, index: Int, random: Random = Random.Default): List<String> =
    (0..4).map { tone -> syllables.mapIndexed { i,s -> s.marked(if(i==index) tone else s.correctTone) }.joinToString(" ") }.distinct().shuffled(random)

internal fun nextToneGridLevel(current: Int, correct: Boolean): Int = if (correct) 2 else 1

/** Tone keys act on the preceding syllable, not on all text in the field. */
internal fun applyKeyboardTone(text: String, tone: Int): String {
    val end = text.length
    val start = text.indexOfLast { it.isWhitespace() || it == '\'' || it == '’' } + 1
    val syllable = text.substring(start,end).lowercase().replace('v','ü').replace("u:","ü")
    if(syllable.none { plainPinyinLetter(it) in "aeiouü" }) return text
    return text.take(start) + ToneSyllable(syllable.map(::plainPinyinLetter).joinToString(""),0).marked(tone)
}

/** Use the catalogue's real syllables to split compact pinyin; ambiguous parses fall back to choices. */
internal fun toneGridSyllables(pinyin: String, characterCount: Int, readings: Collection<String>): List<ToneSyllable>? {
    fun normalized(text: String) = java.text.Normalizer.normalize(text.lowercase().trim(), java.text.Normalizer.Form.NFC)
    fun parse(text: String): ToneSyllable? {
        val marks = text.mapNotNull(::toneOf).filter { it > 0 }
        val plain = text.map(::plainPinyinLetter).joinToString("")
        if (marks.size > 1 || plain.none { it in "aeiouü" } || plain.any { it !in 'a'..'z' && it != 'ü' }) return null
        return ToneSyllable(plain, marks.singleOrNull() ?: 0)
    }
    val syllables = readings.mapNotNull { parse(normalized(it))?.plain }.toSet()
    val parts = normalized(pinyin).split(Regex("[\\s'’]+")).filter(String::isNotBlank)
    if (parts.size == characterCount) return parts.map { parse(it)?.takeIf { part -> part.plain in syllables } ?: return null }
    if (parts.size != 1 || characterCount !in 1..12) return null
    val text = parts.single()
    val solutions = mutableListOf<List<ToneSyllable>>()
    fun split(offset: Int, result: List<ToneSyllable>) {
        if (solutions.size > 1) return
        if (offset == text.length) { if (result.size == characterCount) solutions += result; return }
        if (result.size >= characterCount) return
        for (end in offset+1..minOf(text.length,offset+6)) {
            val syllable = parse(text.substring(offset,end)) ?: continue
            if (syllable.plain in syllables) split(end,result+syllable)
        }
    }
    split(0,emptyList())
    return solutions.singleOrNull()
}

/** Repair deliberately compares tone patterns across one or several syllables. */
internal fun repairToneOptions(pinyin: String,random: Random=Random.Default): List<String> {
    val correct=pinyin.trim()
    val indices=correct.indices.filter { toneOf(correct[it]) in 1..4 }
    if(indices.isEmpty()) return listOf(correct)
    val distractors=linkedSetOf<String>()
    repeat(160) {
        if(distractors.size<4) {
            val count=if(distractors.isEmpty() && indices.size>1) random.nextInt(2,indices.size+1) else random.nextInt(1,indices.size+1)
            val changed=indices.shuffled(random).take(count).toSet()
            val candidate=buildString { correct.forEachIndexed { index,c ->
                append(if(index in changed) renderTone(c,(toneOf(c)!!+random.nextInt(1,5))%5) else c.toString())
            } }
            if(candidate!=correct) distractors+=candidate
        }
    }
    if(distractors.size<4) toneOptions(correct).filter { it!=correct }.forEach { if(distractors.size<4) distractors+=it }
    return (distractors+correct).shuffled(random)
}

/**
 * Builds tone-answer options by replacing one tone-mark character at a time.
 * This also works for pinyin written without spaces (for example, `gāoxìng`).
 */
internal fun toneOptions(pinyin: String): List<String> {
    val correct = pinyin.trim()
    if (correct.isEmpty()) return listOf(pinyin)
    val markedToneIndices = correct.indices.filter { index -> toneOf(correct[index]) in 1..4 }
    // One exercise checks one particular syllable.  Mixing changed syllables
    // between buttons makes the learner compare different things at once.
    val index = markedToneIndices.randomOrNull() ?: return (0..4).map { applyKeyboardTone(correct,it) }.distinct().shuffled()
    val character = correct[index]
    val distractors = (1..4).map { shift ->
        val replacementTone = (toneOf(character)!! + shift) % 5
        correct.replaceRange(index, index + 1, renderTone(character, replacementTone))
    }
    return (distractors + correct).shuffled()
}

/**
 * Tone-choice exercises need a marked vowel. Neutral syllables (for example,
 * `a` for 啊) have no tone to compare, and syllabic nasal interjections such
 * as `ǹg` are too exceptional for this exercise.
 */
internal fun canBuildToneExercise(pinyin: String): Boolean =
    '/' !in pinyin && pinyin.any { plainPinyinLetter(it) in "aeiouü" } && toneOptions(pinyin).size == 5

/** Only consecutive successful single-syllable tone choices unlock the grid. */
internal fun toneGridUnlocked(history: List<Boolean>): Boolean = history.windowed(3).any { it.all { correct -> correct } }

/** Number of tone-mark positions that differ, or null if the spelling changed. */
internal fun toneDifferenceCount(first: String, second: String): Int? {
    if (first.length != second.length) return null
    return first.zip(second).count { (left, right) ->
        if (plainPinyinLetter(left) != plainPinyinLetter(right)) return null
        toneOf(left) != toneOf(right)
    }
}

private fun toneOf(character: Char): Int? = when (character) {
    'a', 'e', 'i', 'o', 'u', 'ü', 'm', 'n' -> 0
    'ā', 'ē', 'ī', 'ō', 'ū', 'ǖ', 'ḿ', 'ń' -> 1
    'á', 'é', 'í', 'ó', 'ú', 'ǘ', 'ň' -> 2
    'ǎ', 'ě', 'ǐ', 'ǒ', 'ǔ', 'ǚ' -> 3
    'à', 'è', 'ì', 'ò', 'ù', 'ǜ', 'ǹ' -> 4
    else -> null
}

private fun plainPinyinLetter(char: Char): Char = when (char) {
    'ā', 'á', 'ǎ', 'à' -> 'a'; 'ē', 'é', 'ě', 'è' -> 'e'; 'ī', 'í', 'ǐ', 'ì' -> 'i'
    'ō', 'ó', 'ǒ', 'ò' -> 'o'; 'ū', 'ú', 'ǔ', 'ù' -> 'u'; 'ǖ', 'ǘ', 'ǚ', 'ǜ' -> 'ü'
    'ḿ' -> 'm'; 'ń', 'ň', 'ǹ' -> 'n'; else -> char
}

private fun renderTone(original: Char, tone: Int): String = when (plainPinyinLetter(original)) {
    'a' -> "aāáǎà"[tone].toString(); 'e' -> "eēéěè"[tone].toString(); 'i' -> "iīíǐì"[tone].toString()
    'o' -> "oōóǒò"[tone].toString(); 'u' -> "uūúǔù"[tone].toString(); 'ü' -> "üǖǘǚǜ"[tone].toString()
    'm' -> if (tone == 2) "ḿ" else "m"
    // Unicode has no precomposed n with a macron. A combining macron keeps
    // the first tone legible and prevents it from collapsing into neutral ng.
    'n' -> when (tone) { 0 -> "n"; 1 -> "n\u0304"; 2 -> "ń"; 3 -> "ň"; else -> "ǹ" }
    else -> original.toString()
}
