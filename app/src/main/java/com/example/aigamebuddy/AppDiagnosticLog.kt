package com.example.aigamebuddy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Small, bounded on-device event log. Never records proxy credentials or image contents. */
object AppDiagnosticLog {
    private const val PREFS = "app_diagnostic_events"
    private const val KEY = "events"
    private const val LIMIT = 120

    @Synchronized
    fun record(context: Context, event: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val entries = read(prefs.getString(KEY, null))
        entries.put(JSONObject()
            .put("time", System.currentTimeMillis())
            .put("event", event.take(500)))
        while (entries.length() > LIMIT) entries.remove(0)
        prefs.edit().putString(KEY, entries.toString()).apply()
    }

    @Synchronized
    fun recent(context: Context, limit: Int = 100): List<String> {
        val entries = read(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
        val start = (entries.length() - limit.coerceIn(1, LIMIT)).coerceAtLeast(0)
        return (start until entries.length()).mapNotNull { index ->
            val item = entries.optJSONObject(index) ?: return@mapNotNull null
            val time = item.optLong("time")
            val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date(time))
            "$date • ${item.optString("event")}"
        }
    }

    private fun read(raw: String?): JSONArray =
        if (raw.isNullOrBlank()) JSONArray() else try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
}
