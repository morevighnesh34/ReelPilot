package com.reelpilot.app.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.reelpilot.app.accessibility.ActionResult
import com.reelpilot.app.automation.*
import com.reelpilot.app.services.MediaAccessService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Access is available only after the user enables our notification listener in Android Settings. */
class MediaSessionBridge(
    context: Context, scope: CoroutineScope,
    private val authorized: () -> Boolean,
    private val shouldPoll: () -> Boolean,
    private val onSample: (PlaybackSample) -> Unit,
    private val onUnavailable: (String) -> Unit
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaAccessService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false
    private var target = ""
    private var controller: MediaController? = null
    private var sessions: List<MediaController> = emptyList()
    private var reportedState: PlaybackState? = null
    private var reportedAtMs = 0L
    private val _access = MutableStateFlow(false)
    val access = _access.asStateFlow()
    val hasTimeline: Boolean get() = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.let { it > 0 } == true && reportedState?.position?.let { it >= 0 } == true && SystemClock.elapsedRealtime() - reportedAtMs < 2000
    private var callback: MediaController.Callback? = null
    private var controllerGeneration = 0L
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { list -> sessions = list.orEmpty(); select() }
    init { scope.launch { while (isActive) { delay(500); if (shouldPoll()) { refreshAccess(); publish() } } } }

    fun refreshAccess() {
        if (!runCatching(authorized).getOrDefault(false)) {
            if (registered) runCatching { manager.removeOnActiveSessionsChangedListener(listener) }
            registered = false; _access.value = false; sessions = emptyList(); detach()
            return
        }
        try {
            if (!registered) {
                manager.addOnActiveSessionsChangedListener(listener, component, handler)
                registered = true; _access.value = true
                refresh()
            }
        } catch (_: SecurityException) { registered = false; _access.value = false; detach() }
    }
    fun target(packageName: String) {
        if (target == packageName) return
        target = packageName; refreshAccess(); select()
    }
    private fun refresh() {
        if (!registered) return
        try { sessions = manager.getActiveSessions(component); select() }
        catch (_: Exception) { detach(); onUnavailable("Media access is unavailable. Grant optional media access, or use exposed playback controls.") }
    }
    private fun select() {
        val matching = sessions.filter { it.packageName == target }
        val selected = matching.singleOrNull() // Multiple sessions are ambiguous; never control an unrelated/background player.
        if (selected?.sessionToken != controller?.sessionToken) {
            detach(); controller = selected
            if (selected != null) {
                val generation = controllerGeneration
                val currentCallback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        if (generation != controllerGeneration) return
                        reportedState = state; reportedAtMs = SystemClock.elapsedRealtime(); publish()
                    }
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        if (generation != controllerGeneration) return
                        reportedState = null; publish()
                    }
                    override fun onSessionDestroyed() {
                        if (generation != controllerGeneration) return
                        detach(); refresh()
                    }
                }
                callback = currentCallback
                runCatching { selected.registerCallback(currentCallback, handler) }
                    .onFailure { detach(); onUnavailable("Media session disconnected. Smart mode waits safely.") }
            }
        }
        if (selected == null) onUnavailable(if (matching.size > 1) "Multiple media sessions for this app; smart completion is ambiguous and waits." else "No media session for this foreground app. Looking for an explicit accessibility timeline.")
        else publish()
    }
    private fun detach() {
        controllerGeneration++
        val oldCallback = callback
        controller?.let { if (oldCallback != null) runCatching { it.unregisterCallback(oldCallback) } }
        callback = null; controller = null; reportedState = null; reportedAtMs = 0L
    }
    private fun publish() {
        val selected = controller ?: return
        // getPlaybackState() can be extrapolated by Android's MediaSessionRecord. It is status-only.
        // Only actual onPlaybackStateChanged callback values qualify as completion samples.
        val reported = reportedState
        val state = reported ?: selected.playbackState ?: return
        val metadata = selected.metadata
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
        // Keep metadata identity in memory only; never log title, notifications or screen text.
        val mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()?.hashCode()?.toString().orEmpty()
        val identity = if (mediaId.isBlank()) "" else "${selected.sessionToken.hashCode()}:$mediaId"
        val playback = when (state.state) {
            PlaybackState.STATE_PLAYING -> VideoPlaybackState.PLAYING
            PlaybackState.STATE_PAUSED -> VideoPlaybackState.PAUSED
            PlaybackState.STATE_STOPPED -> VideoPlaybackState.ENDED
            PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> VideoPlaybackState.BUFFERING
            else -> VideoPlaybackState.UNKNOWN
        }
        onSample(PlaybackSample(selected.packageName, identity, PlaybackSource.MEDIA_SESSION, duration,
            state.position.takeIf { it >= 0 }, playback, state.lastPositionUpdateTime, state.playbackSpeed, reportedTimeline = reported != null))
    }
    fun control(play: Boolean, packageName: String): ActionResult {
        target(packageName); refreshAccess()
        val selected = controller ?: return ActionResult.error("No unique authorized media session for this app.")
        val state = selected.playbackState ?: return ActionResult.error("This media session exposes no playback state/actions.")
        val desiredState = if (play) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        if (state.state == desiredState) return ActionResult.ok(if (play) "Video is already playing." else "Video is already paused.")
        return try {
            val action = if (play) PlaybackState.ACTION_PLAY else PlaybackState.ACTION_PAUSE
            when {
                state.actions and action != 0L -> if (play) selected.transportControls.play() else selected.transportControls.pause()
                state.actions and PlaybackState.ACTION_PLAY_PAUSE != 0L && state.state in setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED) -> {
                    val down = selected.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                    selected.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                    if (!down) return ActionResult.error("Media session rejected its playback toggle.")
                }
                else -> return ActionResult.error("This media session does not expose a supported ${if (play) "Play" else "Pause"} action.")
            }
            ActionResult.ok("${if (play) "Play" else "Pause"} requested through the app's media session; waiting for reported playback state.")
        } catch (_: Exception) { ActionResult.error("The app's media control is unavailable.") }
    }
}
