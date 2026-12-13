package io.github.efebilici.opensolar.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efebilici.opensolar.AppContainer
import io.github.efebilici.opensolar.MainActivity
import io.github.efebilici.opensolar.OpenSolarApp
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.CompanionSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps the process and the single [WatchSession] alive while the app is in the
 * background. It is a host only: all GATT I/O stays in the session.
 */
class WatchLinkService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settingsState = MutableStateFlow(CompanionSettings())
    private lateinit var container: AppContainer
    private var foregroundStarted = false
    private var paused = false

    override fun onCreate() {
        super.onCreate()
        container = (application as OpenSolarApp).container
        createChannel()
        startForegroundSafely()
        container.notificationRelay.start()
        container.callRelay.start()
        container.musicRelay.start()
        container.session.setAutoReconnect(true)
        container.session.connectLastDevice()

        scope.launch {
            container.settings.companion.collectLatest { settings ->
                settingsState.value = settings
                paused = settings.relayPaused
                if (!settings.backgroundEnabled) {
                    stopSelf()
                    return@collectLatest
                }
                updateNotification()
            }
        }
        scope.launch {
            container.session.status.collectLatest {
                updateNotification()
            }
        }
        scope.launch {
            container.session.device.collectLatest {
                updateNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                scope.launch { container.settings.setBackgroundEnabled(false) }
                container.session.disconnect()
                stopSelf()
            }

            ACTION_TOGGLE_PAUSE -> {
                scope.launch { container.settings.setRelayPaused(!paused) }
            }

            ACTION_OPEN -> {
                container.companion.openApp()
            }

            else -> {
                container.session.setAutoReconnect(true)
                container.session.connectLastDevice()
                updateNotification()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        container.notificationRelay.stop()
        container.callRelay.stop()
        container.musicRelay.stop()
        container.session.setAutoReconnect(false)
        container.session.disconnect()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely() {
        val notification = buildNotification(settingsState.value)
        runCatching {
            startForeground(NOTIFICATION_ID, notification)
            foregroundStarted = true
        }.onFailure {
            stopSelf()
        }
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = buildNotification(settingsState.value)
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(settings: CompanionSettings): android.app.Notification {
        val status = container.session.status.value
        val deviceName = container.session.device.value.name
            ?: getString(R.string.app_name)
        val text = when {
            settings.relayPaused -> getString(R.string.companion_status_paused)
            status.state == WatchSession.State.READY ->
                getString(R.string.companion_status_connected, deviceName)

            status.state == WatchSession.State.CONNECTING ||
                status.state == WatchSession.State.DISCOVERING ||
                status.state == WatchSession.State.SCANNING ->
                getString(R.string.companion_status_connecting)

            else -> getString(R.string.companion_status_reconnecting)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WatchLinkService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WatchLinkService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(getString(R.string.companion_service_title))
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(
                R.drawable.ic_launcher,
                getString(
                    if (settings.relayPaused) {
                        R.string.companion_action_resume
                    } else {
                        R.string.companion_action_pause
                    },
                ),
                pauseIntent,
            )
            .addAction(
                R.drawable.ic_launcher,
                getString(R.string.companion_action_disconnect),
                disconnectIntent,
            )
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.companion_service_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.companion_service_channel_description)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "io.github.efebilici.opensolar.action.START_LINK"
        const val ACTION_DISCONNECT = "io.github.efebilici.opensolar.action.DISCONNECT_LINK"
        const val ACTION_TOGGLE_PAUSE = "io.github.efebilici.opensolar.action.TOGGLE_PAUSE"
        const val ACTION_OPEN = "io.github.efebilici.opensolar.action.OPEN_APP"
        const val CHANNEL_ID = "watch_link"
        const val NOTIFICATION_ID = 19
    }
}
