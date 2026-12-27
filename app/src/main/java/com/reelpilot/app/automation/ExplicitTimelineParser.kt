package com.reelpilot.app.automation

/** A percentage, timer elsewhere on screen, or invented app event is not a duration/position timeline. */
object ExplicitTimelineParser {
    private val times = Regex("^(?:(?:video|playback|seek|progress)\\s+)?(\\d{1,2}:\\d{2}(?::\\d{2})?)\\s*(?:/|of)\\s*(\\d{1,2}:\\d{2}(?::\\d{2})?)$")
    fun parse(label: String): Pair<Long, Long>? {
        val match = times.matchEntire(label.trim()) ?: return null
        fun millis(value: String): Long? {
            val parts = value.split(':').map { it.toIntOrNull() ?: return null }
            if (parts.drop(1).any { it !in 0..59 }) return null
            return parts.fold(0L) { total, part -> total * 60 + part } * 1000
        }
        val position = millis(match.groupValues[1]) ?: return null
        val duration = millis(match.groupValues[2]) ?: return null
        if (duration <= 0 || position > duration) return null
        return position to duration
    }
}
