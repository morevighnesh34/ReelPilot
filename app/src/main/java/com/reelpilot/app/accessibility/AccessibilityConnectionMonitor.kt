package com.reelpilot.app.accessibility

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AccessibilityConnectionState { CONNECTED, CONNECTING, DISCONNECTED, PERMISSION_DISABLED }

/** Permission is not a binding. No state is persisted or inferred from an enabled-service list. */
class ConnectionStateTracker(private val graceMs: Long = 15_000) {
    private var waitingSince: Long? = null
    fun observe(permission: Boolean, bound: Boolean, nowMs: Long): AccessibilityConnectionState {
        if (!permission) { waitingSince = null; return AccessibilityConnectionState.PERMISSION_DISABLED }
        if (bound) { waitingSince = null; return AccessibilityConnectionState.CONNECTED }
        val since = waitingSince ?: nowMs.also { waitingSince = it }
        return if (nowMs - since < graceMs) AccessibilityConnectionState.CONNECTING else AccessibilityConnectionState.DISCONNECTED
    }
}

class AccessibilityConnectionMonitor(
    context: Context, scope: CoroutineScope,
    private val permission: () -> Boolean,
    private val liveBinding: () -> Boolean
) {
    private val tracker = ConnectionStateTracker()
    private val _state = MutableStateFlow(AccessibilityConnectionState.PERMISSION_DISABLED)
    val state = _state.asStateFlow()
    private val manager = context.getSystemService(AccessibilityManager::class.java)
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }
    private val listener = AccessibilityManager.AccessibilityStateChangeListener { refresh() }
    init {
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
        manager.addAccessibilityStateChangeListener(listener)
        refresh()
        scope.launch {
            // Fast passive startup checks, then a low-frequency health check. Never start/toggle the service.
            for (delayMs in listOf(250L, 500L, 1000L, 2000L)) { delay(delayMs); refresh() }
            while (isActive) { delay(5000); refresh() }
        }
    }
    fun refresh() {
        _state.value = tracker.observe(runCatching(permission).getOrDefault(false), runCatching(liveBinding).getOrDefault(false), SystemClock.elapsedRealtime())
    }
}
