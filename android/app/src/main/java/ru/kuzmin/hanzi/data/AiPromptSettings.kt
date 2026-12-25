package ru.kuzmin.hanzi.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import ru.kuzmin.hanzi.training.*

fun HanziDatabase.getAiPromptTemplates(): AiPromptTemplates {
    val values = readableDatabase.rawQuery("SELECT key,value FROM application_settings WHERE key IN ('ai_prompt_explain','ai_prompt_check','ai_prompt_error','ai_prompt_memory')", null)
        .use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) } }
    val custom = runCatching { org.json.JSONArray(studyValue("ai-custom-menu") ?: "[]").let { array ->
        List(array.length()) { index -> array.getJSONObject(index).let { CustomAiPrompt(it.getString("title"),it.getString("template")) } }
    } }.getOrDefault(emptyList())
    return AiPromptTemplates(values["ai_prompt_explain"] ?: DEFAULT_AI_EXPLAIN_TEMPLATE,
        values["ai_prompt_check"] ?: DEFAULT_AI_CHECK_TEMPLATE, values["ai_prompt_error"] ?: DEFAULT_AI_ERROR_TEMPLATE,
        values["ai_prompt_memory"] ?: DEFAULT_AI_MEMORY_TEMPLATE, custom)
}

fun HanziDatabase.saveAiPromptTemplates(templates: AiPromptTemplates) {
    saveStudyValue("ai-custom-menu", org.json.JSONArray(templates.custom.filter { it.title.isNotBlank() && it.template.isNotBlank() }
        .map { org.json.JSONObject().put("title",it.title).put("template",it.template) }).toString())
    listOf("ai_prompt_explain" to templates.explain, "ai_prompt_check" to templates.check,
        "ai_prompt_error" to templates.error,"ai_prompt_memory" to templates.memory).forEach { (key, value) ->
        writableDatabase.insertWithOnConflict("application_settings", null, ContentValues().apply {
            put("key", key); put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
