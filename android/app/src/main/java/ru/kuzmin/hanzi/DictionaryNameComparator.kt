package ru.kuzmin.hanzi

import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import ru.kuzmin.hanzi.data.CardSet
import ru.kuzmin.hanzi.data.StudyDictionary

internal fun orderedHomeDictionaries(sets: List<CardSet>, order: List<StudyDictionary>): List<CardSet> {
    val comparator = DictionaryNameComparator()
    val rank = order.mapIndexed { index, row -> row.setId to index }.toMap()
    return sets.filterNot { it.name == "Общий китайский" }.sortedWith(
        compareBy<CardSet> { it.name == "Extra" }
            .thenBy { rank[it.id] ?: Int.MAX_VALUE }
            .thenComparator { a, b -> comparator.compare(a.name, b.name) })
}

/** Alphabetical order with significant punctuation, independent of the device language. */
internal class DictionaryNameComparator : Comparator<String> {
    private val alphabets = listOf(Locale.CHINA, Locale.ENGLISH, Locale.forLanguageTag("ru"), Locale.ROOT)
        .map { Collator.getInstance(it).apply { strength = Collator.SECONDARY } }

    override fun compare(first: String, second: String): Int {
        val extraComparison=(first=="Extra").compareTo(second=="Extra")
        if(extraComparison!=0) return extraComparison
        val a = Normalizer.normalize(first.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        val b = Normalizer.normalize(second.lowercase(Locale.ROOT), Normalizer.Form.NFC)
        val group = scriptGroup(a)
        val groupComparison = group.compareTo(scriptGroup(b))
        if (groupComparison != 0) return groupComparison
        val alphabet = alphabets[group]
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val left = a.codePointAt(i)
            val right = b.codePointAt(j)
            if (left != right) {
                val comparison = if (Character.isLetter(left) && Character.isLetter(right)) {
                    alphabet.compare(String(Character.toChars(left)), String(Character.toChars(right)))
                } else left.compareTo(right)
                if (comparison != 0) return comparison
            }
            i += Character.charCount(left)
            j += Character.charCount(right)
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun scriptGroup(name: String): Int {
        val letter = name.codePoints().filter { Character.isLetter(it) }.findFirst()
        if (!letter.isPresent) return 3
        return when (Character.UnicodeScript.of(letter.asInt)) {
            Character.UnicodeScript.HAN -> 0
            Character.UnicodeScript.LATIN -> 1
            Character.UnicodeScript.CYRILLIC -> 2
            else -> 3
        }
    }
}
