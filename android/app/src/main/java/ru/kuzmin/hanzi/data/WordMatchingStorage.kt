package ru.kuzmin.hanzi.data

import org.json.JSONArray
import org.json.JSONObject
import ru.kuzmin.hanzi.training.WordMatchingBoard
import ru.kuzmin.hanzi.training.PhraseMatchingQueue
import ru.kuzmin.hanzi.training.MatchingBalanceEvent

internal fun matchingBoardJson(board: WordMatchingBoard?, queue: PhraseMatchingQueue? = null, retryPhraseId: Long? = null,stackIds: List<Long>?=null): String {
    if (board == null && queue == null && retryPhraseId == null && stackIds==null) return ""
    val root = JSONObject()
    stackIds?.let { root.put("stackIds",JSONArray(it.distinct())) }
    retryPhraseId?.let { root.put("retryPhrase", it) }
    board?.let { root.put("words", JSONArray(it.wordOrder)).put("translations", JSONArray(it.translationOrder))
        .put("matched", JSONArray(it.matched.toList()))
        .put("leftLayout",JSONArray(it.leftLayout)).put("rightLayout",JSONArray(it.rightLayout))
        .put("balanceEvents", JSONArray().apply { it.balanceEvents.forEach { event ->
            put(JSONObject().put("left", event.left).put("right", event.right)
                .put("leftLost", event.leftLost).put("rightLost", event.rightLost).put("correct", event.correct))
        } }).put("balanceHistoryIncomplete", it.balanceHistoryIncomplete) }
    queue?.let { root.put("phraseWords", JSONArray(it.wordIds)).put("remaining", JSONArray(it.remainingIds))
        .put("shown", JSONArray(it.shownIds)).put("required", JSONArray(it.requiredIds))
        it.drillRemainingIds?.let { drill -> root.put("drillRemaining", JSONArray(drill)) }
        it.drillTotal?.let { total -> root.put("drillTotal",total) }
        it.sourceWords?.let { words -> root.put("sourceWords",JSONArray(words.toList())) } }
    return root.toString()
}

internal fun parseTrainingStack(json: String): List<Long>? = runCatching {
    JSONObject(json).optJSONArray("stackIds")?.let { a -> (0 until a.length()).map { a.getLong(it) }.distinct() }
}.getOrNull()

internal fun parseSentenceRetryPhraseId(json: String): Long? = runCatching {
    JSONObject(json).optLong("retryPhrase", 0).takeIf { it > 0 }
}.getOrNull()

internal fun parsePhraseMatchingQueue(json: String): PhraseMatchingQueue? = runCatching {
    val root = JSONObject(json)
    fun ids(key: String) = root.getJSONArray(key).let { a -> List(a.length()) { a.getLong(it) } }
    val words = ids("phraseWords")
    val remaining = ids("remaining")
    PhraseMatchingQueue(words, remaining, if (root.has("shown")) ids("shown") else words.filter { it !in remaining },
        if (root.has("required")) ids("required") else words,
        if (root.has("drillRemaining")) ids("drillRemaining") else null,
        if(root.has("drillTotal")) root.getInt("drillTotal") else null,
        root.optJSONArray("sourceWords")?.let { a -> (0 until a.length()).mapTo(mutableSetOf()) { a.getString(it) } })
        .takeIf { it.valid() }
}.getOrNull()

internal fun parseMatchingBoard(json: String): WordMatchingBoard? = runCatching {
    val root = JSONObject(json)
    fun ids(key: String) = root.getJSONArray(key).let { array -> List(array.length()) { array.getLong(it) } }
    val matched = ids("matched").toSet()
    val events = root.optJSONArray("balanceEvents")?.let { array -> (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        val left = item.getLong("left")
        val right = item.getLong("right")
        MatchingBalanceEvent(left, right, item.optInt("leftLost"), item.optInt("rightLost"),
            item.optBoolean("correct", left == right))
    } }.orEmpty()
    WordMatchingBoard(ids("words"), ids("translations"), matched, events,
        root.optBoolean("balanceHistoryIncomplete", !root.has("balanceEvents")),
        if(root.has("leftLayout")) ids("leftLayout") else emptyList(),
        if(root.has("rightLayout")) ids("rightLayout") else emptyList()).takeIf { it.valid() }
}.getOrNull()
