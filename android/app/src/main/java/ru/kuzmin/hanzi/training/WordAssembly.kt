package ru.kuzmin.hanzi.training

import kotlin.random.Random

private val fallbackCharacters = "人大小天地中上下水火木金山日月口心手女子".map(Char::toString)

private fun Int.isHanzi(): Boolean = Character.UnicodeScript.of(this) == Character.UnicodeScript.HAN
private fun characters(word: String): List<String> = word.codePoints().toArray().map { String(Character.toChars(it)) }

fun canAssembleWord(word: String): Boolean = word.codePoints().toArray().count(Int::isHanzi) >= 2

/** Fixed non-Hanzi characters stay in the template; repeated characters get unique token IDs. */
fun makeWordAssemblyTask(word: String, candidates: List<String>, random: Random = Random.Default): SentenceOrderTask =
    makeWordAssemblyTask(word,candidates,random) { _, _ -> 0 }

fun makeWordAssemblyTask(word: String, candidates: List<String>, random: Random = Random.Default,
    similarity: (String, String) -> Int): SentenceOrderTask {
    val words = characters(word)
    val missing = words.indices.filter { words[it].codePointAt(0).isHanzi() }.toSet()
    require(missing.size >= 2)
    val present = words.toSet()
    val needed = 10
    val extras = (candidates.flatMap { characters(it).filter { c -> c.codePointAt(0).isHanzi() } } + fallbackCharacters)
        .distinct().filterNot(present::contains).shuffled(random)
        .map { candidate -> candidate to present.maxOf { similarity(it, candidate) } }
        .sortedByDescending { it.second }.map { it.first }
        .take(needed).toMutableList()
    if (extras.size < needed) {
        for (code in 0x4e00..0x9fff) {
            val character = code.toChar().toString()
            if (character !in present && character !in extras) extras += character
            if (extras.size == needed) break
        }
    }
    val correct = missing.sorted().map { "$it|${words[it]}" }
    return SentenceOrderTask(words, missing, (correct + extras.mapIndexed { index, c -> "x$index|$c" }).shuffled(random), word)
}
