package ru.kuzmin.hanzi.data

/** Card content only: database identity and learning progress are never imported here. */
data class CardListRow(
    val hanzi: String,
    val pinyin: String,
    val translation: String,
    val note: String = "",
    val partOfSpeech: String = "",
    val translationEnglish: String = "",
)

object CardListCsv {
    private val columns = listOf("hanzi", "pinyin", "translation", "note", "part_of_speech", "translation_en")

    fun encode(rows: List<CardListRow>): String = "\uFEFF" +
        (listOf(columns) + rows.map { listOf(it.hanzi, it.pinyin, it.translation, it.note, it.partOfSpeech, it.translationEnglish) })
            .joinToString("\r\n", postfix = "\r\n") { fields ->
                fields.joinToString(";") { "\"${it.replace("\"", "\"\"")}\"" }
            }

    fun decode(text: String): List<CardListRow> {
        val source = text.removePrefix("\uFEFF").trim()
        if (source.isEmpty()) return emptyList()
        // Detect the separator outside quoted fields, so translations may contain any separator.
        var quoted = false
        val delimiter = source.firstOrNull { ch ->
            if (ch == '"') quoted = !quoted
            !quoted && ch in ";,\t\r\n"
        }?.takeIf { it in ";,\t" } ?: ';'
        val records = mutableListOf<List<String>>()
        val fields = mutableListOf<String>()
        val value = StringBuilder()
        quoted = false
        var i = 0
        fun field() { fields += value.toString(); value.setLength(0) }
        fun record() { field(); if (fields.any(String::isNotBlank)) records += fields.toList(); fields.clear() }
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '"' && quoted && source.getOrNull(i + 1) == '"' -> { value.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                quoted -> value.append(ch)
                ch == delimiter -> field()
                ch == '\r' || ch == '\n' -> { record(); if (ch == '\r' && source.getOrNull(i + 1) == '\n') i++ }
                else -> value.append(ch)
            }
            i++
        }
        require(!quoted) { "В CSV не закрыта кавычка." }
        record()
        if (records.isEmpty()) return emptyList()
        val header = records.first().map { it.trim().lowercase() }
        val hasHeader = header.containsAll(columns.take(3))
        return records.drop(if (hasHeader) 1 else 0).mapIndexed { index, row ->
            fun get(name: String, position: Int): String =
                row.getOrNull(if (hasHeader) header.indexOf(name) else position).orEmpty().trim()
            val result = CardListRow(get("hanzi", 0), get("pinyin", 1), get("translation", 2),
                get("note", 3), get("part_of_speech", 4), get("translation_en", 5))
            require(result.hanzi.isNotBlank() && result.pinyin.isNotBlank() && result.translation.isNotBlank()) {
                "Запись ${index + 1}: нужны иероглифы, пиньинь и перевод."
            }
            result
        }
    }
}
