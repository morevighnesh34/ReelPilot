package com.reelpilot.app.services

import android.Manifest
import android.app.Service
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Build
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.reelpilot.app.ReelPilotApplication
import com.reelpilot.app.settings.ListeningMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class ForegroundVoiceService : Service() {
    private val runtime get() = (application as ReelPilotApplication).runtime
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { runtime.stopAll(); stopSelf(); return START_NOT_STICKY }
        if (intent == null || ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runtime.showMessage("Microphone permission is required to start a voice session.")
            stopSelf(); return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, ServiceNotifications.VOICE_ID,
                ServiceNotifications.create(this, true, "Preparing microphone · Stop available here"),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } catch (_: Exception) {
            runtime.showMessage("Android blocked the microphone foreground service. Open ReelPilot and start listening while it is visible.")
            stopSelf(); return START_NOT_STICKY
        }
        runtime.voice.onStopped = {
            runtime.showMessage(runtime.voice.state.value.message)
            stopSelf()
        }
        val mode = runCatching { ListeningMode.valueOf(intent.getStringExtra(EXTRA_MODE).orEmpty()) }.getOrDefault(ListeningMode.PUSH_TO_TALK)
        runtime.voice.start(mode, runtime.settings.value.language)
        if (!observing) {
            observing = true
            scope.launch {
                runtime.voice.state.map { it.message }.distinctUntilChanged().collect { message ->
                    if (runtime.voice.state.value.active) getSystemService(NotificationManager::class.java)
                        .notify(ServiceNotifications.VOICE_ID, ServiceNotifications.create(this@ForegroundVoiceService, true, message))
                }
            }
        }
        return START_NOT_STICKY // Never resume a microphone without an explicit user action.
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        runtime.voice.onStopped = null
        runtime.voice.stop(notify = false)
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object {
        const val ACTION_START = "com.reelpilot.app.START_VOICE"
        const val ACTION_STOP = "com.reelpilot.app.STOP_VOICE"
        const val EXTRA_MODE = "mode"
    }
}
