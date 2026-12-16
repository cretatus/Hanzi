package ru.kuzmin.hanzi.training

import kotlin.random.Random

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
    val index = markedToneIndices.random()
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
    pinyin.any { character ->
        plainPinyinLetter(character) in setOf('a', 'e', 'i', 'o', 'u', 'ü') &&
            toneOf(character) in 1..4
    } && toneOptions(pinyin).size == 5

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
