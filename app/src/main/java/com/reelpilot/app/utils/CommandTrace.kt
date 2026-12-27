package com.reelpilot.app.utils

import android.os.SystemClock
import android.util.Log
import com.reelpilot.app.commands.Command

class CommandTrace(val command: Command, val source: String,
    val receivedNanos: Long = SystemClock.elapsedRealtimeNanos(),
    val recognizedNanos: Long = SystemClock.elapsedRealtimeNanos()) {
    var dispatchedNanos: Long = 0; private set
    var completedNanos: Long = 0; private set
    fun dispatched() { if (dispatchedNanos == 0L) dispatchedNanos = SystemClock.elapsedRealtimeNanos() }
    fun completed() { completedNanos = SystemClock.elapsedRealtimeNanos() }
    fun report(success: Boolean): String {
        val dispatch = if (dispatchedNanos != 0L) (dispatchedNanos - receivedNanos) / 1_000_000.0 else null
        val total = if (completedNanos != 0L) (completedNanos - receivedNanos) / 1_000_000.0 else null
        val message = "command=$command source=$source success=$success received_ns=$receivedNanos recognized_ns=$recognizedNanos dispatched_ns=$dispatchedNanos completed_ns=$completedNanos recognition_to_dispatch_ms=$dispatch recognition_to_completion_ms=$total"
        Log.d("ReelPilotLatency", message) // Typed command + monotonic timings only, never raw speech/audio or app metadata.
        return "${command.title}: dispatch ${dispatch?.let { "%.1f".format(it) } ?: "unavailable"} ms · complete ${total?.let { "%.1f".format(it) } ?: "unavailable"} ms"
    }
}
