package ru.kuzmin.hanzi.data

import android.content.ContentValues

internal fun valuesOf(vararg pairs: Pair<String, Any>): ContentValues = ContentValues().apply {
    pairs.forEach { (key,value) -> when(value) {
        is String -> put(key,value)
        is Long -> put(key,value)
        is Int -> put(key,value)
        is Double -> put(key,value)
    } }
}
