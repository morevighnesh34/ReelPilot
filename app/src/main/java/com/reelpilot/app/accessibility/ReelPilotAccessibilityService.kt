package com.reelpilot.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager
import android.view.Display
import android.util.DisplayMetrics
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.reelpilot.app.ReelPilotApplication
import com.reelpilot.app.automation.*
import com.reelpilot.app.utils.CommandTrace
import java.util.Locale
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.*
import kotlin.coroutines.resume

class ReelPilotAccessibilityService : AccessibilityService() {
    private val runtime get() = (application as ReelPilotApplication).runtime
    private var gesturePending = false
    private var registered = false
    private var bound = false
    private var pendingAutomatic = false
    private var requestSequence = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var inspectionJob: Job? = null
    private var lastInspectionMs = 0L
    val hasLiveBinding: Boolean get() = bound && runCatching { serviceInfo != null }.getOrDefault(false)
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                runtime.autoScroll.pause()
                runtime.stopVoice()
                runtime.showMessage("Phone locked: scrolling paused and listening stopped.")
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        bound = true
        runtime.connect(this)
        runtime.updateForegroundApp(currentPackage())
        inspectionJob?.cancel()
        inspectionJob = scope.launch {
            while (isActive && bound) {
                delay(500)
                if (runtime.autoScroll.state.value != ScrollState.STOPPED) {
                    runtime.updateForegroundApp(currentPackage())
                    inspectPlayback()
                }
            }
        }
        if (!registered) {
            ContextCompat.registerReceiver(this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            runtime.updateForegroundApp(currentPackage())
        }
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && SystemClock.elapsedRealtime() - lastInspectionMs >= 250) inspectPlayback()
    }
    override fun onInterrupt() {
        runtime.autoScroll.pause()
        runtime.showMessage("Accessibility interrupted. Auto-scroll paused.")
    }
    private fun detach() {
        bound = false
        inspectionJob?.cancel(); inspectionJob = null
        if (registered) runCatching { unregisterReceiver(screenReceiver) }
        registered = false; gesturePending = false; requestSequence++
        runtime.disconnect(this)
    }
    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        detach()
        scope.cancel()
        super.onDestroy()
    }

    suspend fun performSwipeUp(automatic: Boolean = false, trace: CommandTrace? = null): ActionResult =
        performCustomSwipe(0.5f, 0.78f, 0.5f, 0.25f, runtime.settings.value.gestureDurationMs, automatic, trace)

    suspend fun performSwipeDown(trace: CommandTrace? = null): ActionResult =
        performCustomSwipe(0.5f, 0.25f, 0.5f, 0.78f, runtime.settings.value.gestureDurationMs, trace = trace)

    fun performBack(): ActionResult {
        if (!screenUnlocked()) return ActionResult.error("Unlock the phone before using Back.")
        return try {
            if (performGlobalAction(GLOBAL_ACTION_BACK)) ActionResult.ok("Back performed.")
            else ActionResult.error("Android could not perform Back on this screen.")
        } catch (_: Exception) { ActionResult.error("Accessibility Back is unavailable.") }
    }

    /** Coordinates are fractions of the current usable display, calculated for every gesture. */
    suspend fun performCustomSwipe(startX: Float, startY: Float, endX: Float, endY: Float,
        durationMs: Int = 350, automatic: Boolean = false, trace: CommandTrace? = null): ActionResult {
        if (listOf(startX, startY, endX, endY).any { !it.isFinite() || it !in 0f..1f }) return ActionResult.error("Invalid gesture coordinates.")
        val allowed = targetAllowed(automatic)
        if (allowed != null) return ActionResult.error(allowed)
        if (gesturePending && (automatic || !pendingAutomatic)) return ActionResult.error("A manual gesture is finishing. Duplicate/overlapping swipes are blocked.")
        val bounds = displayBounds()
        if (bounds.width() <= 0 || bounds.height() <= 0) return ActionResult.error("Cannot determine screen size.")
        val path = Path().apply {
            moveTo(bounds.left + bounds.width() * startX, bounds.top + bounds.height() * startY)
            lineTo(bounds.left + bounds.width() * endX, bounds.top + bounds.height() * endY)
        }
        val duration = durationMs.coerceIn(150, 1500).toLong()
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        val request = ++requestSequence
        val result = withTimeoutOrNull(duration + 2000L) {
            suspendCancellableCoroutine { continuation ->
                gesturePending = true
                pendingAutomatic = automatic
                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (request == requestSequence) gesturePending = false
                        trace?.completed()
                        if (continuation.isActive) continuation.resume(ActionResult.ok("Swipe completed."))
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (request == requestSequence) gesturePending = false
                        trace?.completed()
                        if (continuation.isActive) continuation.resume(ActionResult.error("Gesture cancelled by Android or another touch action."))
                    }
                }
                try {
                    trace?.dispatched()
                    // Android cancels an existing dispatched gesture when this manual gesture supersedes it.
                    if (!dispatchGesture(gesture, callback, null)) {
                        if (request == requestSequence) gesturePending = false
                        if (continuation.isActive) continuation.resume(ActionResult.error("Android rejected the gesture. Check accessibility permission."))
                    }
                } catch (_: Exception) {
                    if (request == requestSequence) gesturePending = false
                    if (continuation.isActive) continuation.resume(ActionResult.error("Gesture service is unavailable."))
                }
                // Cancellation stops scheduling, but a dispatched platform gesture must finish its callback.
            }
        } ?: ActionResult.error("Gesture callback timed out. Android did not report completion; connection checks continue.")
        if (request == requestSequence) gesturePending = false
        return result
    }

    fun performPlay(): ActionResult = performPlayback(play = true)
    fun performPlayback(play: Boolean): ActionResult {
        targetAllowed(false)?.let { return ActionResult.error(it) }
        val root = foregroundRoot() ?: return ActionResult.error("No playback controls are exposed by this app.")
        var remaining = 180
        fun find(node: AccessibilityNodeInfo, depth: Int): Boolean {
            if (depth > 12 || remaining-- <= 0) return false
            val label = (node.contentDescription ?: node.text)?.toString()?.trim()?.lowercase(Locale.ROOT)
            if (node.isVisibleToUser && node.isEnabled && label in if (play) playLabels else pauseLabels) {
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                val parent = node.parent
                if (parent != null) {
                    try { if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true }
                    finally { recycleNode(parent) }
                }
            }
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                try { if (find(child, depth + 1)) return true } finally { recycleNode(child) }
            }
            return false
        }
        return try {
            if (find(root, 0)) ActionResult.ok("${if (play) "Play" else "Pause"} accessibility control activated.")
            else ActionResult.error("${if (play) "Play" else "Pause"} unsupported here: no authorized media action or exposed playback button. Use the app's video controls.")
        } catch (_: Exception) { ActionResult.error("Playback controls changed or are unavailable. Try the video's own button.") }
        finally { recycleNode(root) }
    }
    fun currentPackage(): String {
        val root = foregroundRoot() ?: return ""
        return try { root.packageName?.toString().orEmpty() } finally { recycleNode(root) }
    }
    fun targetError(): String? = targetAllowed(false)

    /** Only a visible explicit time-labelled SeekBar/Slider plus an unambiguous playback button is accepted. */
    private fun inspectPlayback() {
        if (!bound || !runtime.shouldInspectPlayback || targetAllowed(false) != null) return
        lastInspectionMs = SystemClock.elapsedRealtime()
        val root = foregroundRoot() ?: return
        var remaining = 180
        var hasPlay = false; var hasPause = false
        val timelines = mutableListOf<Pair<String, Pair<Long, Long>>>()
        fun inspect(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 12 || remaining-- <= 0) return
            if (node.isVisibleToUser && node.isEnabled) {
                val label = (node.contentDescription ?: node.text)?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (label in playLabels) hasPlay = true
                if (label in pauseLabels) hasPause = true
                val type = node.className?.toString().orEmpty()
                if (type.endsWith("SeekBar") || type.endsWith("Slider")) {
                    ExplicitTimelineParser.parse(label)?.let { timelines += (node.viewIdResourceName.orEmpty() to it) }
                }
            }
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                try { inspect(child, depth + 1) } finally { recycleNode(child) }
            }
        }
        try {
            inspect(root, 0)
            val timeline = timelines.singleOrNull()
            if (timeline != null && hasPlay != hasPause) {
                runtime.onPlaybackSample(PlaybackSample(root.packageName.toString(), "ui:${timeline.first}", PlaybackSource.ACCESSIBILITY_TIMELINE,
                    timeline.second.second, timeline.second.first, if (hasPause) VideoPlaybackState.PLAYING else VideoPlaybackState.PAUSED, lastInspectionMs))
            } else if (hasPlay != hasPause) {
                runtime.onPlaybackSample(PlaybackSample(root.packageName.toString(), "ui:controls", PlaybackSource.ACCESSIBILITY_TIMELINE,
                    null, null, if (hasPause) VideoPlaybackState.PLAYING else VideoPlaybackState.PAUSED, lastInspectionMs))
            } else runtime.completion.unavailable("No unambiguous duration/position playback timeline exposed by this app. Smart mode waits; Timer and Manual remain available.")
        } catch (_: Exception) { runtime.completion.unavailable("Playback UI changed or is unavailable. Smart mode waits safely.") }
        finally { recycleNode(root) }
    }

    private fun targetAllowed(automatic: Boolean): String? {
        if (!screenUnlocked()) return "Phone is locked or the screen is off. Unlock it and resume scrolling."
        val root = foregroundRoot() ?: return "No active app window. Open a video feed."
        val target = try { root.packageName?.toString().orEmpty() } finally { recycleNode(root) }
        val protected = target in setOf("com.android.settings", "com.android.systemui", "com.android.documentsui", "com.google.android.documentsui")
            || target.contains("launcher") || target.contains("permissioncontroller") || target.endsWith(".settings")
        if (target.isBlank() || target == packageName || protected) {
            return "Open a video feed and use the floating controls. Gestures are blocked on ReelPilot and protected system screens."
        }
        val supported = target in setOf("com.instagram.android", "com.instagram.lite", "com.facebook.katana", "com.facebook.lite", "com.google.android.youtube")
        if (automatic && !supported && !runtime.settings.value.otherAppsEnabled) return "Auto-scroll paused outside supported apps. Open Reels or Shorts and Resume, or allow other vertical apps in Settings."
        return null
    }

    /** A touched non-focusable overlay may be active; actions still belong to the focused app. */
    private fun foregroundRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (!runtime.overlay.value || (active != null && active.packageName?.toString() != packageName)) return active
        active?.let(::recycleNode)
        for (window in windows) {
            if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isFocused) return window.root
        }
        return null
    }

    private fun screenUnlocked(): Boolean = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun displayBounds(): Rect {
        val root = foregroundRoot()
        if (root != null) {
            val bounds = Rect()
            try { root.getBoundsInScreen(bounds) } finally { recycleNode(root) }
            if (bounds.width() > 0 && bounds.height() > 0) return bounds
        }
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return Rect()
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }
    @Suppress("DEPRECATION")
    private fun recycleNode(node: AccessibilityNodeInfo) { if (Build.VERSION.SDK_INT < 33) node.recycle() }
    companion object {
        private val playLabels = setOf("play", "play video", "play reel", "play the video", "resume", "resume video", "resume reel")
        private val pauseLabels = setOf("pause", "pause video", "pause reel", "pause the video", "pause playback")
    }
}
