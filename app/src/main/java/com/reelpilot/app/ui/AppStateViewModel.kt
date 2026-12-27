package com.reelpilot.app.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.reelpilot.app.ReelPilotApplication
import com.reelpilot.app.commands.Command
import com.reelpilot.app.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppStateViewModel(application: Application) : AndroidViewModel(application) {
    private val runtime = (application as ReelPilotApplication).runtime
    val permissionManager = runtime.permissionManager
    private val _permissions = MutableStateFlow(permissionManager.snapshot())
    val permissions = _permissions.asStateFlow()
    val settings = runtime.settings
    val voice = runtime.voice.state
    val scroll = runtime.autoScroll.state
    val connected = runtime.connected
    val connection = runtime.connection
    val completion = runtime.completion.status
    val playbackHold = runtime.autoScroll.heldByPlayback
    val latency = runtime.latency
    val overlay = runtime.overlay
    val history = runtime.history
    val message = runtime.message
    val foregroundApp = runtime.foregroundApp
    fun refreshPermissions() { _permissions.value = permissionManager.snapshot(); runtime.refreshConnection(); runtime.refreshMediaAccess() }
    fun saveSettings(settings: AppSettings) = runtime.saveSettings(settings)
    fun execute(command: Command) = runtime.execute(command)
    fun toggleVoice(context: Context) = runtime.toggleVoice(context)
    fun toggleOverlay(context: Context) = runtime.toggleOverlay(context)
    fun stopAll() = runtime.stopAll()
    fun showMessage(message: String) = runtime.showMessage(message)
    fun dismissMessage() = runtime.dismissMessage()
}
