package com.reelpilot.app.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.reelpilot.app.MainActivity
import com.reelpilot.app.R

object ServiceNotifications {
    const val VOICE_ID = 1001
    const val OVERLAY_ID = 1002
    const val VOICE_CHANNEL = "voice_sessions"
    const val OVERLAY_CHANNEL = "floating_controls"

    fun create(context: Context, voice: Boolean, text: String): Notification {
        val channelId = if (voice) VOICE_CHANNEL else OVERLAY_CHANNEL
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channelId,
            if (voice) "Voice listening" else "Floating controls", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val target = if (voice) ForegroundVoiceService::class.java else FloatingOverlayService::class.java
        val stop = PendingIntent.getService(context, if (voice) 1 else 2,
            Intent(context, target).setAction(if (voice) ForegroundVoiceService.ACTION_STOP else FloatingOverlayService.ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, channelId).setSmallIcon(R.drawable.ic_reelpilot)
            .setContentTitle(if (voice) "ReelPilot voice session" else "ReelPilot floating controls")
            .setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop all", stop).build()
    }
}
