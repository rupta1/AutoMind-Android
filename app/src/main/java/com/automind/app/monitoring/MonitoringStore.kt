package com.automind.app.monitoring
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
class MonitoringStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("automind_monitoring", Context.MODE_PRIVATE)
    data class Event(val timestamp: Long, val category: String, val message: String)
    @Synchronized fun append(category: String, message: String) {
        val old = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        old.put(JSONObject().put("timestamp", System.currentTimeMillis()).put("category", category.take(48)).put("message", message.take(240)))
        val bounded = JSONArray()
        for (i in (old.length() - MAX).coerceAtLeast(0) until old.length()) bounded.put(old.getJSONObject(i))
        prefs.edit().putString(KEY, bounded.toString()).apply()
    }
    @Synchronized fun recent(limit: Int = 20): List<Event> {
        val data = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        val start = (data.length() - limit.coerceIn(1, MAX)).coerceAtLeast(0)
        return (start until data.length()).mapNotNull { i ->
            runCatching { data.getJSONObject(i).let { Event(it.optLong("timestamp"), it.optString("category"), it.optString("message")) } }.getOrNull()
        }.reversed()
    }
    fun clear() { prefs.edit().remove(KEY).apply() }
    private companion object { const val KEY = "events"; const val MAX = 100 }
}
