package ru.kuzmin.hanzi.data

import java.text.Normalizer

private val phrasePunctuation = setOf(
    CharCategory.CONNECTOR_PUNCTUATION, CharCategory.DASH_PUNCTUATION,
    CharCategory.START_PUNCTUATION, CharCategory.END_PUNCTUATION,
    CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
    CharCategory.OTHER_PUNCTUATION,
)
private val meaningfulMarks = setOf('%', '‰', '‱', '#', '@', '&', '*', '/', '\\')

/** Formatting is not a new phrase; keep letters, digits and meaningful symbols. */
fun phraseContentKey(content: String): String {
    val text = Normalizer.normalize(content, Normalizer.Form.NFC).filterNot(Char::isWhitespace)
    return buildString {
        var index = 0
        while (index < text.length) {
            if (text[index].category !in phrasePunctuation || text[index] in meaningfulMarks) {
                append(text[index++])
            } else {
                val start = index
                while (index < text.length && text[index].category in phrasePunctuation && text[index] !in meaningfulMarks) index++
                // Decimal points, dates, times and number ranges are not mere formatting.
                if (start > 0 && index < text.length && text[start - 1].isDigit() && text[index].isDigit()) {
                    append(text.substring(start, index))
                }
            }
        }
    }
}

/** Keep one existing ID, never merge or overwrite the histories of legacy duplicates. */
fun uniquePhrasesByContent(phrases: List<DictionaryPhrase>, preferredSetId: Long? = null): List<DictionaryPhrase> {
    val representatives = phrases.groupBy { phraseContentKey(it.content) }.mapValues { (_, group) ->
        group.firstOrNull { it.setId == preferredSetId } ?: group.first()
    }
    return phrases.map { representatives.getValue(phraseContentKey(it.content)) }
        .distinctBy { phraseContentKey(it.content) }
}
