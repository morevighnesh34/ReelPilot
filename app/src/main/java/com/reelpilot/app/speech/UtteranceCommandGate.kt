package com.reelpilot.app.speech

import com.reelpilot.app.commands.Command
import com.reelpilot.app.commands.CommandProcessor

/** One accepted command per utterance, including partial/final disagreement. */
class UtteranceCommandGate(private val parser: CommandProcessor = CommandProcessor()) {
    private var candidate = ""
    private var stableSince = 0L
    private var observations = 0
    private var committed = false
    fun partial(phrase: String, confidence: Float?, nowMs: Long, fast: Boolean): Command? {
        if (committed || !fast) return null
        val normalized = parser.normalize(phrase)
        if (normalized !in safePartials || confidence == null || !confidence.isFinite() || confidence < 0.85f) {
            candidate = ""; observations = 0; return null
        }
        if (candidate != normalized) { candidate = normalized; stableSince = nowMs; observations = 1; return null }
        observations++
        if (observations < 2 || nowMs - stableSince < 80) return null
        return parser.parse(normalized)?.also { committed = true }
    }
    fun final(phrase: String): Command? {
        if (committed) return null
        committed = true
        return parser.parse(phrase)
    }
    val hasCommitted get() = committed
    companion object {
        private val safePartials = setOf("next", "down", "previous", "up", "back", "go back", "scroll down", "scroll up", "next video", "previous video")
    }
}

data class SpeechCommandResult(val phrase: String, val command: Command?, val receivedNanos: Long,
    val recognizedNanos: Long, val partial: Boolean)
