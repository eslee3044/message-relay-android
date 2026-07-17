package com.example.messagerelay

import android.content.Context
import org.json.JSONArray

class RelayStore(context: Context) {
    private val prefs = context.getSharedPreferences("relay_store", Context.MODE_PRIVATE)
    fun isRunning() = prefs.getBoolean("running", false)
    fun setRunning(value: Boolean) = prefs.edit().putBoolean("running", value).apply()
    fun rules(): List<RelayRule> = runCatching {
        val a = JSONArray(prefs.getString("rules", "[]")); List(a.length()) { RelayRule.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())
    fun saveRules(items: List<RelayRule>) = prefs.edit().putString("rules", JSONArray().apply { items.forEach { put(it.json()) } }.toString()).apply()
    fun logs(): List<RelayLog> = runCatching {
        val a = JSONArray(prefs.getString("logs", "[]")); List(a.length()) { RelayLog.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())
    fun addLog(log: RelayLog) { saveLogs((listOf(log) + logs()).take(100)) }
    fun clearLogs() = saveLogs(emptyList())
    private fun saveLogs(items: List<RelayLog>) = prefs.edit().putString("logs", JSONArray().apply { items.forEach { put(it.json()) } }.toString()).apply()
}
