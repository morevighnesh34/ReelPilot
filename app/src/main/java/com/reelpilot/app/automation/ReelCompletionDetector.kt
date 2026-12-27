package com.reelpilot.app.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VideoPlaybackState { UNKNOWN, PLAYING, PAUSED, BUFFERING, ENDED }
enum class PlaybackSource { MEDIA_SESSION, ACCESSIBILITY_TIMELINE }
data class PlaybackSample(
    val packageName: String, val contentId: String, val source: PlaybackSource,
    val durationMs: Long?, val positionMs: Long?, val state: VideoPlaybackState,
    val updatedAtMs: Long, val speed: Float = 1f, val reportedTimeline: Boolean = true
) {
    val identity: String get() = "$packageName:${source.name}:$contentId:$durationMs"
}
data class CompletionStatus(
    val playback: VideoPlaybackState = VideoPlaybackState.UNKNOWN,
    val available: Boolean = false,
    val message: String = "No verified completion signal. Smart mode waits; choose Timer or Manual if needed.",
    val source: PlaybackSource? = null
)

/** Consumes real provider samples, never projected positions or an elapsed fixed timer. */
class ReelCompletionDetector {
    private val _status = MutableStateFlow(CompletionStatus())
    val status = _status.asStateFlow()
    private var previous: PlaybackSample? = null
    private var seenStart = false
    private var progressed = false
    private var consumed: String? = null
    private var awaitingChange: String? = null

    fun unavailable(message: String) { _status.value = CompletionStatus(message = message) }
    fun reset() { previous = null; seenStart = false; progressed = false; consumed = null; awaitingChange = null; _status.value = CompletionStatus() }
    fun awaitNextContent() {
        awaitingChange = previous?.identity
        seenStart = false; progressed = false
        _status.value = _status.value.copy(playback = VideoPlaybackState.UNKNOWN, available = false, message = "Waiting for distinct next-video data; repeated old signals are ignored.")
    }
    fun cancelNavigation() { awaitingChange = null }

    /** True at most once per content identity, after credible progression from its beginning. */
    fun observe(sample: PlaybackSample, allowCompletion: Boolean = true): Boolean {
        val duration = sample.durationMs
        val position = sample.positionMs
        val valid = sample.reportedTimeline && !sample.contentId.isBlank() && duration != null && duration in 500L..3_600_000L && position != null && position in 0..duration + 250
        _status.value = CompletionStatus(sample.state, valid, if (valid) "Real ${sample.source.name.lowercase().replace('_', ' ')} timeline; waiting for verified completion." else "Playback state available, but duration/position or content identity is missing. Smart mode waits.", sample.source)
        if (!valid) { previous = null; seenStart = false; progressed = false; return false }
        if (awaitingChange == sample.identity || consumed == sample.identity) {
            _status.value = _status.value.copy(available = false, message = "Waiting for distinct next-video data; no repeat completion trigger.")
            return false
        }
        if (previous?.identity != sample.identity) {
            previous = null; seenStart = false; progressed = false; awaitingChange = null; consumed = null
        }
        val before = previous
        val atBeginning = position!! <= minOf(1000L, duration!! / 10)
        if (atBeginning) seenStart = true
        if (sample.state == VideoPlaybackState.PAUSED || sample.state == VideoPlaybackState.BUFFERING || sample.state == VideoPlaybackState.UNKNOWN) {
            previous = sample
            return false
        }
        if (before != null && sample.updatedAtMs <= before.updatedAtMs) return false // Cached / projected samples cannot complete.
        var looped = false
        if (before != null && before.positionMs != null && before.state == VideoPlaybackState.PLAYING) {
            val elapsed = sample.updatedAtMs - before.updatedAtMs
            val delta = position - before.positionMs
            val plausible = elapsed in 1..10_000 && before.speed.isFinite() && before.speed > 0 && delta >= 0 && delta <= elapsed * before.speed + 750
            looped = seenStart && progressed && before.positionMs >= duration - 250 && position <= 250 && elapsed in 1..2000
            if (!plausible && !looped) { seenStart = atBeginning; progressed = false }
            else if (plausible && delta >= 50 && seenStart) progressed = true
        }
        val terminal = position >= duration && sample.state in setOf(VideoPlaybackState.PLAYING, VideoPlaybackState.ENDED)
        val stoppedAtEnd = sample.state == VideoPlaybackState.ENDED && position >= duration - 100 && before?.positionMs != null && before.positionMs >= duration - 250
        previous = sample
        if (allowCompletion && seenStart && progressed && (terminal || stoppedAtEnd || looped)) {
            consumed = sample.identity
            _status.value = _status.value.copy(message = "Verified end reached; completion consumed once.")
            return true
        }
        return false
    }
}
