package ru.kuzmin.hanzi.training

/** Immutable known-word snapshot with session-local, content-keyed segmentation results. */
class PhraseVocabulary(knownWords: Collection<String> = emptyList()) {
    private class Node {
        val children = mutableMapOf<Char, Node>()
        var word: String? = null
    }

    private val root = Node()
    private val segments = mutableMapOf<String, List<String>?>()
    private val targetedSegments = mutableMapOf<Pair<String, String>, List<String>?>()
    val distractorWords = knownWords.map(String::trim).filter(String::isNotBlank).distinct()

    init {
        val suffix = Regex("\\d+$")
        distractorWords.map { it.replace(suffix, "") }.filter(String::isNotBlank).forEach { word ->
            var node = root
            word.forEach { character -> node = node.children.getOrPut(character) { Node() } }
            node.word = word
        }
    }

    /** Preserves the existing greedy longest-known-word rule; unknown phrases are cached too. */
    @Synchronized
    fun words(content: String): List<String>? {
        if (segments.containsKey(content)) return segments[content]
        val text = content.filter { it in '\u3400'..'\u9fff' }
        val result = mutableListOf<String>()
        var offset = 0
        while (offset < text.length) {
            var node = root
            var position = offset
            var longest: String? = null
            while (position < text.length) {
                node = node.children[text[position]] ?: break
                node.word?.let { longest = it }
                position++
            }
            val word = longest ?: run {
                segments[content] = null
                return null
            }
            result += word
            offset += word.length
        }
        val answer = result.takeIf { it.isNotEmpty() }?.toList()
        segments[content] = answer
        return answer
    }

    /** A longer known word must not swallow the card being tested (e.g. 喝茶 / 茶). */
    @Synchronized
    fun wordsContaining(content: String, target: String): List<String>? {
        val key = content to target
        if (targetedSegments.containsKey(key)) return targetedSegments[key]
        val usual = words(content)
        if (usual == null || target.isBlank()) return null
        if (target in usual) return usual
        val text = content.filter { it in '\u3400'..'\u9fff' }
        var start = text.indexOf(target)
        while (start >= 0) {
            val before = if (start == 0) emptyList() else words(text.substring(0, start))
            val end = start + target.length
            val after = if (end == text.length) emptyList() else words(text.substring(end))
            if (before != null && after != null) {
                return (before + target + after).also { targetedSegments[key] = it }
            }
            start = text.indexOf(target, start + 1)
        }
        targetedSegments[key] = null
        return null
    }

    /** Preserve explicit import boundaries, but split multiword fragments into known words. */
    fun wordsWithBoundaries(content: String, fragments: List<String>): List<String>? {
        if (fragments.isEmpty() || fragments.any { it.isBlank() } ||
            fragments.joinToString("") != content.filter { it in '\u3400'..'\u9fff' }) return null
        val result = mutableListOf<String>()
        for (fragment in fragments) result += words(fragment) ?: return null
        return result
    }
}
