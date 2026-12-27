package com.reelpilot.app.utils

import android.content.Context
import android.content.Intent
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.ContextCompat
import com.reelpilot.app.accessibility.*
import com.reelpilot.app.automation.AutoScrollManager
import com.reelpilot.app.automation.*
import com.reelpilot.app.media.MediaSessionBridge
import com.reelpilot.app.commands.Command
import com.reelpilot.app.commands.CommandProcessor
import com.reelpilot.app.data.SettingsRepository
import com.reelpilot.app.permissions.PermissionManager
import com.reelpilot.app.services.FloatingOverlayService
import com.reelpilot.app.services.ForegroundVoiceService
import com.reelpilot.app.settings.AppSettings
import com.reelpilot.app.speech.VoiceRecognitionManager
import com.reelpilot.app.speech.VoiceFeedbackManager
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class HistoryEntry(val phrase: String, val result: String, val success: Boolean,
    val time: String = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")))

/** A single application-scoped controller connects Activity, overlay, voice, and accessibility. */
class AppRuntime(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository = SettingsRepository(context)
    val permissionManager = PermissionManager(context)
    private val _settings = MutableStateFlow(AppSettings())
    val settings = _settings.asStateFlow()
    private val _overlay = MutableStateFlow(false)
    val overlay = _overlay.asStateFlow()
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history = _history.asStateFlow()
    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    private val _foregroundApp = MutableStateFlow("")
    val foregroundApp = _foregroundApp.asStateFlow()
    private val gateway = ConnectedGateway()
    private val connectionMonitor = AccessibilityConnectionMonitor(context, scope,
        { permissionManager.snapshot().accessibility }, { gateway.service?.hasLiveBinding == true })
    val connection = connectionMonitor.state
    val connected = connection.map { it == AccessibilityConnectionState.CONNECTED }.stateIn(scope, SharingStarted.Eagerly, false)
    private val writes = Mutex()
    private var pendingWrites = 0
    private val parser = CommandProcessor()
    private val _latency = MutableStateFlow("No command timing recorded yet.")
    val latency = _latency.asStateFlow()
    private val spokenFeedback = VoiceFeedbackManager(context)
    val completion = ReelCompletionDetector()
    private var videoPausedByUser = false
    private var observedPlaybackPaused = false
    private var manualNavigationInFlight = false
    val voice = VoiceRecognitionManager(context, onCommand = { result ->
        val command = result.command
        if (command == null) {
            val message = "Unknown command. Try Next, Previous, Back, Pause scrolling, Pause video, Play video or Stop."
            showMessage(message); addHistory(result.phrase, ActionResult.error(message))
        } else execute(command, result.phrase, CommandTrace(command, if (result.partial) "speech_partial" else "speech_final", result.receivedNanos, result.recognizedNanos))
    }, fastCommands = { settings.value.fastCommands })
    val autoScroll = AutoScrollManager(scope, gateway, ::showMessage,
        { value -> saveSettings(settings.value.copy(intervalSeconds = value)) }, { completion.awaitNextContent() })
    val media: MediaSessionBridge = MediaSessionBridge(context, scope, permissionManager::mediaAccessGranted,
        { autoScroll.state.value != ScrollState.STOPPED }, ::onPlaybackSample,
        { message -> if (!mediaTimelineAvailable()) completion.unavailable(message) })
    val shouldInspectPlayback: Boolean get() = autoScroll.state.value != ScrollState.STOPPED && !mediaTimelineAvailable()
    private fun mediaTimelineAvailable(): Boolean = runCatching { media.hasTimeline }.getOrDefault(false)

    init {
        scope.launch {
            try {
                repository.settings.collect { value ->
                    if (pendingWrites == 0) applySettings(value)
                }
            } catch (_: Exception) { showMessage("Settings could not be loaded. Defaults are in use.") }
        }
    }
    fun saveSettings(value: AppSettings) {
        val valid = value.validated()
        applySettings(valid)
        pendingWrites++
        scope.launch {
            try { writes.withLock { repository.save(valid) } }
            catch (_: Exception) { showMessage("Settings could not be saved. Check available device storage.") }
            finally { pendingWrites-- }
        }
    }
    private fun applySettings(value: AppSettings) {
        _settings.value = value
        autoScroll.setInterval(value.intervalSeconds)
        autoScroll.setMode(value.autoScrollMode)
        updatePlaybackHold()
        if (!value.voiceFeedback) spokenFeedback.close()
    }
    fun connect(service: ReelPilotAccessibilityService) {
        gateway.service = service
        connectionMonitor.refresh()
    }
    fun disconnect(service: ReelPilotAccessibilityService) {
        if (gateway.service !== service) return
        gateway.service = null
        connectionMonitor.refresh()
        autoScroll.onDisconnected(); stopVoice()
    }
    fun refreshConnection() { connectionMonitor.refresh() }
    fun updateForegroundApp(packageName: String) {
        if (_foregroundApp.value == packageName) return
        _foregroundApp.value = packageName
        completion.reset()
        observedPlaybackPaused = false
        updatePlaybackHold()
        media.target(packageName)
    }
    fun refreshMediaAccess() { media.refreshAccess() }
    fun onPlaybackSample(sample: PlaybackSample) {
        if (sample.packageName != foregroundApp.value) return
        when (sample.state) {
            VideoPlaybackState.PAUSED, VideoPlaybackState.BUFFERING -> observedPlaybackPaused = true
            VideoPlaybackState.PLAYING, VideoPlaybackState.ENDED -> observedPlaybackPaused = false
            VideoPlaybackState.UNKNOWN -> Unit
        }
        updatePlaybackHold()
        val completed = completion.observe(sample, autoScroll.state.value == ScrollState.RUNNING &&
            autoScroll.mode.value == com.reelpilot.app.settings.AutoScrollMode.SMART && !autoScroll.heldByPlayback.value && !manualNavigationInFlight)
        if (completed) autoScroll.onCompletion()
    }
    private fun updatePlaybackHold() {
        autoScroll.setPlaybackPaused(videoPausedByUser || observedPlaybackPaused, settings.value.scrollWhilePaused)
    }
    fun overlayVisible(visible: Boolean) { _overlay.value = visible }
    fun showMessage(message: String) { _message.value = message }
    fun dismissMessage() { _message.value = "" }

    fun execute(command: Command, phrase: String = command.title, trace: CommandTrace = CommandTrace(command, "button")) {
        // Stop has no suspension point, so it cancels future work immediately.
        if (command == Command.NEXT || command == Command.PREVIOUS) {
            if (manualNavigationInFlight) {
                finishCommand(command, phrase, ActionResult.error("A manual gesture is finishing. Duplicate swipe blocked."), trace)
                return
            }
            manualNavigationInFlight = true
            autoScroll.manualCommandStarting()
            completion.awaitNextContent()
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                val result = try { if (command == Command.NEXT) gateway.next(false, trace) else gateway.previous(trace) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { ActionResult.error("Gesture unavailable. Check accessibility connection.") }
                if (result.success) { videoPausedByUser = false; observedPlaybackPaused = false; updatePlaybackHold() }
                else completion.cancelNavigation()
                finishCommand(command, phrase, result, trace)
                } finally {
                    manualNavigationInFlight = false
                    autoScroll.manualCommandFinished()
                }
            }
            return
        }
        // Non-gesture commands are synchronous; no coroutine hop or recognition cooldown in their action path.
        trace.dispatched()
        val result = try {
                when (command) {
                    Command.NEXT, Command.PREVIOUS -> ActionResult.error("Gesture already routed.")
                    Command.BACK -> { autoScroll.manualCommandStarting(); val result = gateway.back(); autoScroll.manualCommandFinished(); result }
                    Command.VIDEO_PLAY -> {
                        autoScroll.manualCommandStarting()
                        val result = controlVideo(play = true)
                        if (result.success) videoPausedByUser = false
                        updatePlaybackHold(); autoScroll.manualCommandFinished(); result
                    }
                    Command.VIDEO_PAUSE -> {
                        videoPausedByUser = true; updatePlaybackHold()
                        controlVideo(play = false)
                    }
                    Command.SCROLL_PAUSE -> autoScroll.pause()
                    Command.SCROLL_RESUME -> autoScroll.resume()
                    Command.AUTO_SCROLL_ON -> {
                        if (autoScroll.state.value == ScrollState.STOPPED) completion.reset()
                        autoScroll.start()
                    }
                    Command.AUTO_SCROLL_OFF -> autoScroll.stop()
                    Command.SPEED_UP -> { autoScroll.faster(); ActionResult.ok("Interval: ${autoScroll.interval.value} seconds.") }
                    Command.SPEED_DOWN -> { autoScroll.slower(); ActionResult.ok("Interval: ${autoScroll.interval.value} seconds.") }
                    Command.STOP -> { stopAll(); ActionResult.ok("Scrolling and listening stopped.") }
                }
        } catch (_: Exception) { ActionResult.error("Action failed. Check permissions and try again.") }
        finishCommand(command, phrase, result, trace)
    }
    private fun controlVideo(play: Boolean): ActionResult {
        val service = gateway.service ?: return ActionResult.error("Accessibility is not connected. Video pause request holds auto-scroll until Play or a new video.")
        val target = service.currentPackage()
        if (target.isBlank() || target == context.packageName || service.targetError() != null) return ActionResult.error("Open your video app and use the floating playback controls.")
        val mediaResult = media.control(play, target)
        if (mediaResult.success) return mediaResult
        return service.performPlayback(play)
    }
    private fun finishCommand(command: Command, phrase: String, result: ActionResult, trace: CommandTrace) {
        if (trace.completedNanos == 0L) trace.completed()
        _latency.value = trace.report(result.success)
        addHistory(phrase, result)
        if (!result.success || command !in setOf(Command.NEXT, Command.PREVIOUS)) showMessage(result.message)
        if (result.success) {
            feedback()
            if (settings.value.voiceFeedback && !voice.state.value.active && command !in setOf(Command.NEXT, Command.PREVIOUS)) spokenFeedback.speak(result.message)
        }
    }
    private fun addHistory(phrase: String, result: ActionResult) {
        _history.value = (listOf(HistoryEntry(phrase, result.message, result.success)) + _history.value).take(40)
    }

    /** Called only by a user gesture from the visible Activity or visible overlay. */
    fun toggleVoice(from: Context, fromOverlay: Boolean = false) {
        spokenFeedback.stop()
        if (voice.state.value.active) { stopVoice(); return }
        if (!permissionManager.snapshot().microphone) { showMessage("Open ReelPilot Setup and grant microphone permission first."); return }
        if (fromOverlay && !overlay.value) { showMessage("Open ReelPilot to start voice listening."); return }
        try {
            ContextCompat.startForegroundService(from, Intent(from, ForegroundVoiceService::class.java)
                .setAction(ForegroundVoiceService.ACTION_START).putExtra(ForegroundVoiceService.EXTRA_MODE, settings.value.listeningMode.name))
        } catch (_: Exception) {
            showMessage("Android blocked background microphone startup. Open ReelPilot and tap the microphone while the app is visible.")
        }
    }
    fun stopVoice() {
        voice.stop()
        context.stopService(Intent(context, ForegroundVoiceService::class.java))
    }
    fun stopAll() {
        autoScroll.stop(); stopVoice()
        showMessage("Scrolling and listening stopped.")
    }
    fun toggleOverlay(from: Context) {
        if (overlay.value) { context.stopService(Intent(context, FloatingOverlayService::class.java)); return }
        if (!permissionManager.snapshot().overlay) { showMessage("Grant Display over other apps in Setup before starting floating controls."); return }
        try { ContextCompat.startForegroundService(from, Intent(from, FloatingOverlayService::class.java)) }
        catch (_: Exception) { showMessage("Android could not start floating controls. Open ReelPilot and try again.") }
    }

    private fun feedback() {
        if (settings.value.vibrationFeedback) runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private class ConnectedGateway : GestureGateway {
        var service: ReelPilotAccessibilityService? = null
        override val connected get() = service?.hasLiveBinding == true
        private fun missing() = ActionResult.error("Enable ReelPilot accessibility in Setup to use this control.")
        suspend fun next(automatic: Boolean, trace: CommandTrace) = service?.performSwipeUp(automatic, trace) ?: missing()
        suspend fun previous(trace: CommandTrace) = service?.performSwipeDown(trace) ?: missing()
        override suspend fun swipeNext(automatic: Boolean): ActionResult {
            val trace = CommandTrace(Command.NEXT, "automatic")
            val result = next(automatic, trace)
            if (trace.completedNanos == 0L) trace.completed()
            trace.report(result.success)
            return result
        }
        override suspend fun swipePrevious() = service?.performSwipeDown() ?: missing()
        override fun back() = service?.performBack() ?: missing()
        override fun play() = service?.performPlay() ?: missing()
    }
}
