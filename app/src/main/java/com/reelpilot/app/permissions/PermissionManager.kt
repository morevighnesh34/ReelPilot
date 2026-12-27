package com.reelpilot.app.permissions

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.reelpilot.app.accessibility.ReelPilotAccessibilityService
import com.reelpilot.app.services.MediaAccessService

data class PermissionState(val microphone: Boolean = false, val overlay: Boolean = false,
    val accessibility: Boolean = false, val notifications: Boolean = false, val mediaAccess: Boolean = false)

class PermissionManager(private val context: Context) {
    fun snapshot(): PermissionState {
        val component = ComponentName(context, ReelPilotAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').mapNotNull(ComponentName::unflattenFromString).any { it == component }
        return PermissionState(
            microphone = granted(Manifest.permission.RECORD_AUDIO),
            overlay = Settings.canDrawOverlays(context),
            accessibility = enabled,
            notifications = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS),
            mediaAccess = mediaAccessGranted()
        )
    }
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun mediaAccessGranted(): Boolean {
        val component = ComponentName(context, MediaAccessService::class.java)
        return Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            .split(':').mapNotNull(ComponentName::unflattenFromString).any { it == component }
    }
    fun mediaAccessIntent() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    fun accessibilityIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun overlayIntent() = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
    fun appSettingsIntent() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
