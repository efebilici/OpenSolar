package io.github.efebilici.opensolar.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.efebilici.opensolar.OpenSolarApp

class SolarNotificationListener : NotificationListenerService() {

    private val relay
        get() = (application as OpenSolarApp).container.notificationRelay

    override fun onListenerConnected() {
        super.onListenerConnected()
        relay.onListenerConnected()
        (application as OpenSolarApp).container.musicRelay.refresh()
    }

    override fun onListenerDisconnected() {
        relay.onListenerDisconnected()
        (application as OpenSolarApp).container.musicRelay.refresh()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) relay.onNotification(sbn)
    }
}
