package ru.kuzmin.hanzi.training

/** Immutable known-word snapshot with session-local, content-keyed segmentation results. */
class PhraseVocabulary private constructor(
    knownWords: Collection<String> = emptyList(),
    val newWordLimit: Int = 0,
    private val phraseOnlyWords: Set<String>,
    private val base: PhraseVocabulary?,
) {
    constructor(knownWords: Collection<String> = emptyList(), newWordLimit: Int = 0) :
        this(knownWords, newWordLimit, emptySet(), null)
    private class Node {
        val children = mutableMapOf<Char, Node>()
        var word: String? = null
    }

    private val root = Node()
    private val segments = mutableMapOf<String, List<String>?>()
    private val targetedSegments = mutableMapOf<Pair<String, String>, List<String>?>()
    val distractorWords: List<String> = base?.distractorWords
        ?: knownWords.map(String::trim).filter { it.isNotBlank() && !it.all(Char::isDigit) }.distinct()

    init {
        val suffix = Regex("\\d+$")
        (if (base == null) distractorWords else phraseOnlyWords).map { it.replace(suffix, "") }
            .filter(String::isNotBlank).forEach { word ->
            var node = root
            word.forEach { character -> node = node.children.getOrPut(character) { Node() } }
            node.word = word
        }
    }

    internal fun withLinkedWords(linkedWords: Collection<String>): PhraseVocabulary {
        if (newWordLimit == 0) return this
        val extras = linkedWords.map { it.trim().replace(Regex("\\d+$"), "") }
            .filter { it.isNotEmpty() && !it.all(Char::isDigit) }.toSet() - knownKeys
        return if (extras.isEmpty()) this else PhraseVocabulary(emptyList(), newWordLimit, extras, this)
    }

    private val knownKeys: Set<String> by lazy { base?.knownKeys ?: distractorWords.map { it.replace(Regex("\\d+$"), "") }.toSet() }
    internal fun withinNewWordLimit(words: List<String>): Boolean =
        words.asSequence().filter { it in phraseOnlyWords }.distinct().count() <= newWordLimit

    /** Preserves the existing greedy longest-known-word rule; unknown phrases are cached too. */
    @Synchronized
    fun words(content: String): List<String>? {
        if (segments.containsKey(content)) return segments[content]
        val text = content
        val result = mutableListOf<String>()
        var offset = 0
        while (offset < text.length) {
            if (text[offset] !in '\u3400'..'\u9fff') { offset++; continue }
            val known = base?.longestAt(text, offset)
            val local = longestAt(text, offset)
            val longest = if ((known?.length ?: 0) > (local?.length ?: 0)) known else local
            val word = longest ?: run {
                segments[content] = null
                return null
            }
            result += word
            offset += word.length
        }
        val answer = result.takeIf { it.isNotEmpty() && withinNewWordLimit(it) }?.toList()
        segments[content] = answer
        return answer
    }

    private fun longestAt(text: String, offset: Int): String? {
        var node = root
        var longest: String? = null
        for (index in offset until text.length) {
            node = node.children[text[index]] ?: break
            node.word?.let { longest = it }
        }
        return longest
    }

    /** A longer known word must not swallow the card being tested (e.g. 喝茶 / 茶). */
    @Synchronized
    fun wordsContaining(content: String, target: String): List<String>? {
        val key = content to target
        if (targetedSegments.containsKey(key)) return targetedSegments[key]
        val usual = words(content)
        if (usual == null || target.isBlank()) return null
        if (target in usual) return usual
        val text = content
        var start = text.indexOf(target)
        while (start >= 0) {
            val beforeText = text.substring(0, start)
            val before = if (beforeText.none { it in '\u3400'..'\u9fff' }) emptyList() else words(beforeText)
            val end = start + target.length
            val afterText = text.substring(end)
            val after = if (afterText.none { it in '\u3400'..'\u9fff' }) emptyList() else words(afterText)
            if (before != null && after != null) {
                val complete = before + target + after
                if (withinNewWordLimit(complete)) return complete.also { targetedSegments[key] = it }
            }
            start = text.indexOf(target, start + 1)
        }
        targetedSegments[key] = null
        return null
    }

    /** Preserve explicit import boundaries, but split multiword fragments into known words. */
    fun wordsWithBoundaries(content: String, fragments: List<String>): List<String>? {
        if (fragments.isEmpty() || fragments.any { it.isBlank() }) return null
        // Imported boundaries can contain numeric tokens. They are fixed text, not words.
        val chineseFragments = fragments.flatMap { fragment ->
            Regex("[\u3400-\u9fff]+").findAll(fragment).map { it.value }.toList()
        }
        if (chineseFragments.joinToString("") != content.filter { it in '\u3400'..'\u9fff' }) return null
        val result = mutableListOf<String>()
        var offset = 0
        for (fragment in chineseFragments) {
            val start = content.indexOf(fragment, offset)
            if (start < offset || content.substring(offset, start).any { it in '\u3400'..'\u9fff' }) return null
            result += words(fragment) ?: return null
            offset = start + fragment.length
        }
        return result.takeIf(::withinNewWordLimit)
    }
}
