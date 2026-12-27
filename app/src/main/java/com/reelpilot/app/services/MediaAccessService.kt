package com.reelpilot.app.services

import android.service.notification.NotificationListenerService
import com.reelpilot.app.ReelPilotApplication

/** No notification contents are read or stored; the system binding authorizes active media sessions. */
class MediaAccessService : NotificationListenerService() {
    override fun onListenerConnected() { (application as ReelPilotApplication).runtime.refreshMediaAccess() }
    override fun onListenerDisconnected() { (application as ReelPilotApplication).runtime.refreshMediaAccess() }
}
