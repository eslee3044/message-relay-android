package com.example.messagerelay

import android.content.Context
import org.json.JSONArray

class RelayStore(context: Context) {
    private val prefs = context.getSharedPreferences("relay_store", Context.MODE_PRIVATE)
    fun isRunning() = prefs.getBoolean("running", false)
    fun setRunning(value: Boolean) = prefs.edit().putBoolean("running", value).apply()
    fun rules(): List<RelayRule> = synchronized(lock) {
        readItems("rules") { RelayRule.from(it) }
    }

    fun saveRules(items: List<RelayRule>) = synchronized(lock) {
        prefs.edit().putString("rules", JSONArray().apply { items.forEach { put(it.json()) } }.toString()).apply()
    }

    fun logs(): List<RelayLog> = synchronized(lock) {
        readItems("logs") { RelayLog.from(it) }.sortedByDescending { it.time }
    }

    fun addLog(log: RelayLog) = synchronized(lock) {
        val updated = (listOf(log) + readItems("logs") { RelayLog.from(it) }.sortedByDescending { it.time }).take(100)
        saveLogs(updated)
    }

    fun clearLogs() = synchronized(lock) { saveLogs(emptyList()) }

    private fun saveLogs(items: List<RelayLog>) =
        prefs.edit().putString("logs", JSONArray().apply { items.forEach { put(it.json()) } }.toString()).apply()

    private fun <T> readItems(key: String, decode: (org.json.JSONObject) -> T): List<T> {
        val array = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                runCatching { decode(array.getJSONObject(index)) }.getOrNull()?.let(::add)
            }
        }
    }

    private companion object {
        val lock = Any()
    }
}
