package com.lyratmini.jarvis

import android.content.Context
import org.json.JSONObject

private const val MEMORY_PREFS_NAME = "assistant_memory"

class AssistantMemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences(MEMORY_PREFS_NAME, Context.MODE_PRIVATE)

    fun readAll(): Map<String, String> {
        return prefs.all.mapNotNull { (key, value) ->
            val text = value as? String ?: return@mapNotNull null
            key to text
        }.toMap()
    }

    fun upsert(key: String, value: String): Map<String, String> {
        prefs.edit().putString(key.normalizedMemoryKey(), value).apply()
        return readAll()
    }

    fun delete(key: String): Map<String, String> {
        prefs.edit().remove(key.normalizedMemoryKey()).apply()
        return readAll()
    }

    fun toJsonObject(): JSONObject {
        val json = JSONObject()
        readAll().toSortedMap().forEach { (key, value) ->
            json.put(key, value)
        }
        return json
    }

    private fun String.normalizedMemoryKey(): String {
        return trim().lowercase().replace(Regex("[^a-z0-9_\\-]+"), "_").trim('_').ifBlank { "note" }
    }
}
