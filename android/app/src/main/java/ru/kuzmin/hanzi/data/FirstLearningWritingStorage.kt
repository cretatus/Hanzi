package ru.kuzmin.hanzi.data

import org.json.JSONArray
import org.json.JSONObject

private const val KEY = "first-learning-writing"

/** Content identity keeps pending practice valid after a backup remaps card IDs. */
internal data class FirstLearningWriting(val hanzi: String, val pinyin: String, val completed: Int = 0)

internal fun HanziDatabase.learnedWordWritingEnabled(): Boolean = studyValue("learned-word-writing-enabled") != "0"

internal fun HanziDatabase.clearFirstLearningWritingQueue() = saveStudyValue(KEY, null)

internal fun HanziDatabase.firstLearningWritingQueue(): List<FirstLearningWriting> {
    if (!learnedWordWritingEnabled()) return emptyList()
    val array = JSONArray(studyValue(KEY) ?: "[]")
    return List(array.length()) { i ->
        val item = array.getJSONObject(i)
        FirstLearningWriting(item.getString("hanzi"), item.getString("pinyin"), item.optInt("completed", 0))
    }
}

private fun HanziDatabase.saveFirstLearningWritingQueue(queue: List<FirstLearningWriting>) {
    saveStudyValue(KEY, if (queue.isEmpty()) null else JSONArray().apply {
        queue.forEach { put(JSONObject().put("hanzi", it.hanzi).put("pinyin", it.pinyin).put("completed", it.completed)) }
    }.toString())
}

internal fun HanziDatabase.enqueueFirstLearningWriting(cardId: Long) {
    if (!learnedWordWritingEnabled()) return
    val card = getCardsByIds(listOf(cardId)).firstOrNull() ?: return
    val queue = firstLearningWritingQueue()
    saveFirstLearningWritingQueue(queue + FirstLearningWriting(card.hanzi, card.pinyin))
}

internal fun HanziDatabase.advanceFirstLearningWriting(entry: FirstLearningWriting, total: Int) = withAnswerTransaction {
    val queue = firstLearningWritingQueue()
    if (queue.firstOrNull() == entry) {
        val next = entry.copy(completed = entry.completed + 1)
        saveFirstLearningWritingQueue(if (next.completed < total) listOf(next) + queue.drop(1) else queue.drop(1))
    }
}
