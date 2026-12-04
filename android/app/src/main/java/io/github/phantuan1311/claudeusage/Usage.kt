package io.github.phantuan1311.claudeusage

import org.json.JSONObject
import java.time.OffsetDateTime

class Window(val pct: Double?, val resetsAt: Long?)

class Usage(val fiveHour: Window, val sevenDay: Window) {
    companion object {
        fun parse(json: String?): Usage? {
            if (json.isNullOrBlank()) return null
            return try {
                val o = JSONObject(json)
                Usage(win(o, "five_hour"), win(o, "seven_day"))
            } catch (e: Exception) {
                null
            }
        }

        private fun win(o: JSONObject, key: String): Window {
            val w = o.optJSONObject(key) ?: return Window(null, null)
            val pct = if (w.isNull("utilization")) null else w.optDouble("utilization").takeIf { !it.isNaN() }
            val reset = if (w.isNull("resets_at")) null else w.optString("resets_at").takeIf { it.isNotBlank() }
            val at = reset?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            return Window(pct?.coerceIn(0.0, 100.0), at)
        }
    }
}
