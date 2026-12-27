package com.example.aigamebuddy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight on-device experience memory.
 *
 * A changed screen is only a weak progress signal, not proof that an action
 * was successful. The UI labels these outcomes as heuristic observations.
 */
object GameLearningEngine {
    private const val PREFS = "game_learning"
    private const val LOG = "experience_log"
    private const val MAX_ENTRIES = 40

    @Synchronized
    fun recordAction(
        context: Context,
        gameType: String,
        action: String,
        reason: String,
        frameDigest: String
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val entries = readEntries(prefs.getString(LOG, null))
        entries.put(
            JSONObject()
                .put("time", System.currentTimeMillis())
                .put("gameType", gameType.take(40))
                .put("action", action.take(20))
                .put("reason", reason.take(160))
                .put("frameDigest", frameDigest)
                .put("outcome", "pending")
        )
        while (entries.length() > MAX_ENTRIES) entries.remove(0)
        prefs.edit().putString(LOG, entries.toString()).apply()
    }

    @Synchronized
    fun evaluateLatestAction(context: Context, currentDigest: String): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val entries = readEntries(prefs.getString(LOG, null))
        if (entries.length() == 0) return "Belum ada pengalaman."
        val last = entries.optJSONObject(entries.length() - 1) ?: return "Belum ada pengalaman."
        if (last.optString("outcome") != "pending") return last.optString("outcome")
        val previousDigest = last.optString("frameDigest")
        val outcome = if (previousDigest.isNotBlank() && previousDigest != currentDigest) {
            "screen_changed_heuristic"
        } else {
            "screen_unchanged_heuristic"
        }
        last.put("outcome", outcome)
        prefs.edit().putString(LOG, entries.toString()).apply()
        return outcome
    }

    fun learningContext(context: Context, gameType: String): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val entries = readEntries(prefs.getString(LOG, null))
        val matching = mutableListOf<JSONObject>()
        for (i in (entries.length() - 1 downTo 0)) {
            val item = entries.optJSONObject(i) ?: continue
            if (item.optString("gameType") != gameType) continue
            matching += item
            if (matching.size == 8) break
        }

        val lines = matching.take(5).map { item ->
            "${item.optString("action")} -> ${item.optString("outcome")}: ${item.optString("reason")}"
        }.toMutableList()

        // Consecutive unchanged frames are only a no-progress warning, never proof of failure.
        var unchangedStreak = 0
        var repeatedActionStreak = 0
        var previousAction = ""
        for (item in matching) {
            val outcome = item.optString("outcome")
            if (outcome == "screen_unchanged_heuristic") {
                unchangedStreak++
                val action = item.optString("action")
                if (action == previousAction) repeatedActionStreak++ else repeatedActionStreak = 1
                previousAction = action
            } else if (outcome == "screen_changed_heuristic") {
                break
            } else {
                break
            }
        }

        if (unchangedStreak >= 2) {
            lines += "ADAPTIVE CAUTION: $unchangedStreak recent actions had unchanged-screen signals."
            if (repeatedActionStreak >= 2) {
                lines += "The latest action '$previousAction' repeated without visible screen change; do not repeat it automatically. Reassess the scene and choose a different low-risk action or wait."
            } else {
                lines += "Reassess the scene before acting; prefer wait or a different low-risk action rather than repeating blindly."
            }
        }
        return if (lines.isEmpty()) "No prior experience for this game category."
        else lines.joinToString("\n")
    }

    fun experienceCount(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return readEntries(prefs.getString(LOG, null)).length()
    }

    private fun readEntries(raw: String?): JSONArray {
        if (raw.isNullOrBlank()) return JSONArray()
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }
}
