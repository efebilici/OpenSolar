package io.github.efebilici.opensolar.companion

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efebilici.opensolar.MainActivity
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.CompanionSettings
import io.github.efebilici.opensolar.data.SettingsStore
import io.github.efebilici.opensolar.service.SolarNotificationListener
import io.github.efebilici.opensolar.service.WatchLinkService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class LauncherApp(val packageName: String, val label: String)

data class CallSetupState(
    val working: Boolean = false,
    val lastResult: Boolean? = null,
)

class CompanionController(
    private val context: Context,
    private val session: WatchSession,
    private val settings: SettingsStore,
    private val callRelay: CallRelay,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val appContext = context.applicationContext
    private val testMessageId = AtomicInteger(0)
    private val _callSetup = MutableStateFlow(CallSetupState())

    val settingsFlow: Flow<CompanionSettings> = settings.companion
    val callSetup: StateFlow<CallSetupState> = _callSetup.asStateFlow()

    fun hasSavedDevice(): Boolean = session.hasSavedDevice()

    /**
     * Re-arm the foreground service when the app is opened after a process
     * restart. This is deliberately app-open only; there is no boot receiver.
     */
    fun ensureBackgroundService() {
        scope.launch {
            val current = settings.companion.first()
            if (!current.backgroundEnabled || !session.hasSavedDevice()) return@launch
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, WatchLinkService::class.java)
                    .setAction(WatchLinkService.ACTION_START),
            )
        }
    }

    /** Returns false when there is no saved watch to keep connected. */
    fun setBackgroundEnabled(enabled: Boolean, onResult: (Boolean) -> Unit = {}) {
        if (enabled && !session.hasSavedDevice()) {
            onResult(false)
            return
        }
        scope.launch {
            settings.setBackgroundEnabled(enabled)
            if (enabled) {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, WatchLinkService::class.java)
                        .setAction(WatchLinkService.ACTION_START),
                )
            } else {
                appContext.stopService(Intent(appContext, WatchLinkService::class.java))
            }
            onResult(true)
        }
    }

    fun disconnect() {
        scope.launch { settings.setBackgroundEnabled(false) }
        appContext.stopService(Intent(appContext, WatchLinkService::class.java))
        session.disconnect()
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        scope.launch { settings.setNotificationsEnabled(enabled) }
    }

    fun setOtpFilter(enabled: Boolean) {
        scope.launch { settings.setOtpFilter(enabled) }
    }

    fun setCallsEnabled(enabled: Boolean) {
        scope.launch { settings.setCallsEnabled(enabled) }
    }

    fun setMusicEnabled(enabled: Boolean) {
        scope.launch { settings.setMusicEnabled(enabled) }
    }

    fun setAppAllowed(packageName: String, allowed: Boolean) {
        scope.launch { settings.setAppAllowed(packageName, allowed) }
    }

    fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(appContext)
            .contains(appContext.packageName)

    fun openNotificationAccess() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    fun requestNotificationRebind() {
        if (!hasNotificationAccess()) return
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(appContext, SolarNotificationListener::class.java),
            )
        }
    }

    fun hasPhonePermission(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.READ_PHONE_STATE,
    ) == PackageManager.PERMISSION_GRANTED

    fun hasAnswerPermission(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ANSWER_PHONE_CALLS,
    ) == PackageManager.PERMISSION_GRANTED

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun installedLauncherApps(): List<LauncherApp> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { info ->
                val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString() ?: packageName
                LauncherApp(packageName, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun openApp() {
        appContext.startActivity(
            Intent(appContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    fun refreshCallRelay() = callRelay.refresh()

    /**
     * Writes the official BT-call switch. The UI confirms this with the user;
     * disabling it is the rollback. The classic pairing itself is done by the
     * system Bluetooth settings, not by a hidden bond API.
     */
    fun setWatchCallMode(enabled: Boolean) {
        if (_callSetup.value.working) return
        _callSetup.value = CallSetupState(working = true)
        scope.launch {
            val ok = session.sendCommandWithAck(RawProtocol.btSwitch(enabled), 0x91)
            if (ok) settings.setWatchCallMode(enabled)
            _callSetup.value = CallSetupState(working = false, lastResult = ok)
        }
    }

    fun isWatchBonded(): Boolean = runCatching {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = appContext.getSystemService(BluetoothManager::class.java) ?: return false
        val adapter = manager.adapter ?: return false
        val address = session.device.value.address
        val name = session.device.value.name
        adapter.bondedDevices?.any { device ->
            (!address.isNullOrBlank() && device.address.equals(address, ignoreCase = true)) ||
                (!name.isNullOrBlank() && device.name?.contains(name, ignoreCase = true) == true)
        } == true
    }.getOrDefault(false)

    fun openBluetoothSettings() {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    /** Read-only watch settings queries. Responses appear in the debug log. */
    fun readWatchSettings() {
        scope.launch {
            session.sendQuery(RawProtocol.socialSwitches())
            delay(250)
            session.sendQuery(RawProtocol.supportedSocialTypes())
            delay(250)
            session.sendQuery(RawProtocol.featureSwitches())
            delay(250)
            session.sendQuery(RawProtocol.btConnectionState())
        }
    }

    /**
     * Read-only recorded-workout capture (count -> sessions -> points).
     * Tries the last 7 days first, then 30 days when no sessions are found.
     */
    fun readWorkoutHistory() {
        if (session.status.value.state != WatchSession.State.READY) {
            session.logMessage("workout read: watch not connected")
            return
        }
        if (session.isHistoryQueryActive()) {
            session.logMessage("workout read: another history query is active; try again")
            return
        }
        scope.launch {
            try {
                withContext(Dispatchers.Main.immediate) { session.setSyncing(true) }
                val now = System.currentTimeMillis()
                var result = session.queryWorkoutHistory(now - WEEK_MS, now)
                if (result != null && result.count.sessionFrames == 0) {
                    session.logMessage("workout read: no sessions in 7 days; trying 30 days")
                    result = session.queryWorkoutHistory(now - MONTH_MS, now)
                }
                if (result == null) {
                    session.logMessage("workout read: count failed or timed out")
                } else {
                    session.logMessage(
                        "workout read done: sessions=${result.sessions.size} " +
                            "points=${result.points.size} complete=${result.complete}",
                    )
                }
            } catch (exception: Exception) {
                session.logMessage("workout read failed: ${exception.message}")
            } finally {
                withContext(Dispatchers.Main.immediate) { session.setSyncing(false) }
            }
        }
    }

    fun sendTestNotification() {
        val frame = RawProtocol.notification(
            RawProtocol.WatchMessage(
                id = nextTestId(),
                type = RawProtocol.SocialType.SMS,
                title = context.getString(R.string.test_notification_title),
                content = context.getString(R.string.test_notification_body),
            ),
        )
        scope.launch { session.sendMessage(frame) }
    }

    fun sendTestCall() {
        scope.launch {
            session.sendMessage(
                RawProtocol.incomingCall(
                    id = nextTestId(),
                    name = context.getString(R.string.call_incoming),
                ),
            )
            delay(3_000)
            session.sendMessage(
                RawProtocol.hangUpCall(
                    id = nextTestId(),
                    name = context.getString(R.string.call_ended),
                ),
            )
        }
    }

    fun sendTestMusic() {
        val frame = RawProtocol.musicInfo(
            title = "OpenSolar",
            playback = RawProtocol.MusicPlayback.PLAYING,
            volume = 50,
            durationMillis = 180_000,
            positionMillis = 0,
        )
        scope.launch { session.sendMusicFrame(frame) }
    }

    fun clearMusicDisplay() {
        scope.launch { session.sendMusicFrame(RawProtocol.clearMusic()) }
    }

    private fun nextTestId(): Int =
        testMessageId.updateAndGet { current -> if (current >= 0xFFFE) 1 else current + 1 }

    private companion object {
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        const val MONTH_MS = 30L * 24 * 60 * 60 * 1000
    }
}
