package com.reelpilot.app.automation

import com.reelpilot.app.accessibility.ActionResult
import com.reelpilot.app.accessibility.GestureGateway
import com.reelpilot.app.settings.AutoScrollMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ScrollState { STOPPED, RUNNING, PAUSED }

/** Scope is owned by the app runtime; a service connection is required for every gesture. */
class AutoScrollManager(
    private val scope: CoroutineScope,
    private val gestures: GestureGateway,
    private val onError: (String) -> Unit = {},
    private val onIntervalChange: (Int) -> Unit = {},
    private val onNavigationStarting: () -> Unit = {}
) {
    private val _state = MutableStateFlow(ScrollState.STOPPED)
    val state: StateFlow<ScrollState> = _state.asStateFlow()
    private val _interval = MutableStateFlow(15)
    val interval: StateFlow<Int> = _interval.asStateFlow()
    private var job: Job? = null
    private var manualCommands = 0
    private val _mode = MutableStateFlow(AutoScrollMode.TIMER)
    val mode = _mode.asStateFlow()
    private val _heldByPlayback = MutableStateFlow(false)
    val heldByPlayback = _heldByPlayback.asStateFlow()
    fun setMode(mode: AutoScrollMode) {
        if (_mode.value == mode) return
        _mode.value = mode
        job?.cancel(); job = null
        if (mode == AutoScrollMode.MANUAL_ONLY) stop()
        else if (_state.value == ScrollState.RUNNING) schedule()
    }
    fun setPlaybackPaused(paused: Boolean, allowWhilePaused: Boolean = false) {
        val held = paused && !allowWhilePaused
        if (_heldByPlayback.value == held) return
        _heldByPlayback.value = held
        job?.cancel(); job = null
        if (!held && _state.value == ScrollState.RUNNING) schedule()
    }
    fun manualCommandStarting() { manualCommands++; job?.cancel(); job = null }
    fun manualCommandFinished() {
        manualCommands = (manualCommands - 1).coerceAtLeast(0)
        if (manualCommands == 0 && _state.value == ScrollState.RUNNING) schedule()
    }
    fun onCompletion() {
        if (manualCommands > 0 || _mode.value != AutoScrollMode.SMART || _state.value != ScrollState.RUNNING || _heldByPlayback.value || job?.isActive == true) return
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { swipeOnce() }
    }

    fun setInterval(seconds: Int) {
        val value = seconds.coerceIn(3, 120)
        if (_interval.value == value) return
        _interval.value = value
        if (_state.value == ScrollState.RUNNING) schedule()
    }
    fun faster() { setInterval(_interval.value - 3); onIntervalChange(_interval.value) }
    fun slower() { setInterval(_interval.value + 3); onIntervalChange(_interval.value) }

    fun start(): ActionResult {
        if (_mode.value == AutoScrollMode.MANUAL_ONLY) return ActionResult.error("Manual mode: only voice/button gestures run. Choose Smart or Timer to enable automation.")
        if (!gestures.connected) return ActionResult.error("Enable ReelPilot accessibility before starting auto-scroll.")
        if (_state.value == ScrollState.RUNNING) return ActionResult.ok("Auto-scroll is already running.")
        _state.value = ScrollState.RUNNING
        schedule()
        return ActionResult.ok(if (_mode.value == AutoScrollMode.SMART) "Smart auto-scroll armed. Waiting for verified completion; no timer fallback." else "Auto-scroll started. Next video in ${_interval.value} seconds.")
    }
    fun pause(): ActionResult {
        job?.cancel(); job = null
        if (_state.value != ScrollState.STOPPED) _state.value = ScrollState.PAUSED
        return ActionResult.ok(if (_state.value == ScrollState.STOPPED) "Auto-scroll is off." else "Auto-scroll paused.")
    }
    fun resume(): ActionResult = if (_state.value == ScrollState.PAUSED) start()
        else ActionResult.ok(if (_state.value == ScrollState.RUNNING) "Auto-scroll is running." else "Auto-scroll is off. Say Auto scroll on to enable it.")
    fun stop(): ActionResult {
        job?.cancel(); job = null; _state.value = ScrollState.STOPPED
        return ActionResult.ok("Auto-scroll stopped.")
    }
    fun onDisconnected() { stop(); onError("Accessibility binding ended. Scrolling stopped while Android reconnects.") }
    fun close() { stop() }

    private fun schedule() {
        job?.cancel()
        job = null
        if (manualCommands > 0 || _mode.value != AutoScrollMode.TIMER || _heldByPlayback.value) return
        job = scope.launch {
            while (isActive && _state.value == ScrollState.RUNNING) {
                delay(_interval.value * 1000L)
                if (!gestures.connected) { onDisconnected(); break }
                if (!swipeOnce()) break
            }
        }
    }
    private suspend fun swipeOnce(): Boolean {
        if (_heldByPlayback.value || _state.value != ScrollState.RUNNING) return false
        if (!gestures.connected) { onDisconnected(); return false }
        onNavigationStarting()
        val result = try { gestures.swipeNext(automatic = true) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { ActionResult.error("The automatic gesture failed. Resume to try again.") }
        if (!result.success) { pause(); onError(result.message); return false }
        return true
    }
}
