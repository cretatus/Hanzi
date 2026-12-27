package ru.kuzmin.hanzi.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import ru.kuzmin.hanzi.training.DeferredDrillItem
import ru.kuzmin.hanzi.training.DeferredDrillQueue

internal const val DEFERRED_DRILL_KEY = "deferred_drill_queue"

/** Use inside the answer transaction when the queue changes with an answer. */
internal fun deferredDrillJson(queue: DeferredDrillQueue): String {
    fun items(values: List<DeferredDrillItem>) = JSONArray().apply {
        values.forEach { put(JSONObject().put("card", it.cardId).put("type", it.exerciseType.name)) }
    }
    val root = JSONObject().put("pending", items(queue.pending)).put("active", items(queue.active))
    root.put("stackFailures",JSONArray(queue.stackFailures))
    root.put("ordinary", JSONArray().apply { queue.ordinary.forEach {
        put(JSONObject().put("card", it.cardId).put("wait", it.remainingAnswers))
    } })
    root.put("corrections", JSONArray().apply { queue.corrections.forEach {
        put(JSONObject().put("card",it.cardId).put("type",it.exerciseType.name).put("guided",it.guided)
            .put("failedType",it.failedType?.name))
    } })
    queue.seriesIds?.let { root.put("series", JSONArray(it)) }
    queue.seriesTotal?.let { root.put("total",it) }
    return root.toString()
}

internal fun HanziDatabase.saveDeferredDrillQueue(queue: DeferredDrillQueue) {
    val json = deferredDrillJson(queue)
    val values = ContentValues().apply { put("key", DEFERRED_DRILL_KEY); put("value", json) }
    check(writableDatabase.insertWithOnConflict("application_settings", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
}

internal fun HanziDatabase.loadDeferredDrillQueue(): DeferredDrillQueue {
    val json = readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key = ?", arrayOf(DEFERRED_DRILL_KEY))
        .use { if (it.moveToFirst()) it.getString(0) else return DeferredDrillQueue() }
    return parseDeferredDrillQueue(json)
}

internal fun parseDeferredDrillQueue(json: String): DeferredDrillQueue {
    val root = JSONObject(json)
    fun items(name: String): List<DeferredDrillItem> {
        val array = root.getJSONArray(name)
        return List(array.length()) { index ->
            val item = array.getJSONObject(index)
            DeferredDrillItem(item.getLong("card"), ExerciseType.valueOf(item.getString("type")))
        }
    }
    val series = root.optJSONArray("series")?.let { array -> List(array.length()) { array.getLong(it) } }
    val ordinary = root.optJSONArray("ordinary")?.let { array -> List(array.length()) { index ->
        val item = array.getJSONObject(index)
        ru.kuzmin.hanzi.training.OrdinaryMatchingRetry(item.getLong("card"), item.optInt("wait", 2).coerceAtLeast(0))
    }.distinctBy { it.cardId } }.orEmpty()
    val corrections = root.optJSONArray("corrections")?.let { array -> List(array.length()) { index ->
        val item = array.getJSONObject(index)
        ru.kuzmin.hanzi.training.CardCorrection(item.getLong("card"),ExerciseType.valueOf(item.getString("type")),item.optBoolean("guided"),
            item.optString("failedType").takeIf { it.isNotBlank() }?.let(ExerciseType::valueOf))
    }.distinctBy { it.cardId } }.orEmpty()
    val stackFailures = root.optJSONArray("stackFailures")?.let { values ->
        List(values.length()) { values.getLong(it) }.distinct()
    }.orEmpty()
    return DeferredDrillQueue(items("pending"), items("active"), series,if(root.has("total")) root.getInt("total") else null, ordinary, corrections,stackFailures)
}
