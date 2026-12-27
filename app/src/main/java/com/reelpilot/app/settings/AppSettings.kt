package com.reelpilot.app.settings

enum class ListeningMode { PUSH_TO_TALK, HANDS_FREE }
enum class AutoScrollMode(val label: String) { SMART("Smart completion"), TIMER("Fixed timer"), MANUAL_ONLY("Manual only") }

data class AppSettings(
    val intervalSeconds: Int = 15,
    val gestureDurationMs: Int = 350,
    val language: String = "en-IN",
    val overlayOpacity: Float = 0.9f,
    val overlayScale: Float = 1f,
    val soundFeedback: Boolean = false,
    val vibrationFeedback: Boolean = true,
    val listeningMode: ListeningMode = ListeningMode.PUSH_TO_TALK,
    // A preference shown at start, never permission to begin swiping on launch.
    val autoScrollDefault: Boolean = false,
    val otherAppsEnabled: Boolean = false,
    val autoScrollMode: AutoScrollMode = AutoScrollMode.TIMER,
    val voiceFeedback: Boolean = false,
    val fastCommands: Boolean = true,
    val scrollWhilePaused: Boolean = false
) {
    fun validated() = copy(
        soundFeedback = false, // V1's legacy toggle can never reintroduce gesture tones.
        intervalSeconds = intervalSeconds.coerceIn(3, 120),
        gestureDurationMs = gestureDurationMs.coerceIn(150, 1500),
        language = language.takeIf { it in languages } ?: "en-IN",
        overlayOpacity = if (overlayOpacity.isFinite()) overlayOpacity.coerceIn(0.35f, 1f) else 0.9f,
        overlayScale = if (overlayScale.isFinite()) overlayScale.coerceIn(0.75f, 1.25f) else 1f
    )
    companion object {
        val languages = mapOf("en-IN" to "English · India", "en-US" to "English · US", "en-GB" to "English · UK")
    }
}
