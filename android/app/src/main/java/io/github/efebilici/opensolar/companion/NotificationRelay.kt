package io.github.efebilici.opensolar.companion

import android.app.Notification
import android.content.Context
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.CompanionSettings
import io.github.efebilici.opensolar.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Turns allowlisted Android notifications into LS18 message frames.
 *
 * Notification text is held only in memory for the duration of the send.
 * The debug log records the event size, never its content.
 */
class NotificationRelay(
    context: Context,
    private val session: WatchSession,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private val ownPackage = appContext.packageName
    private var relayScope: CoroutineScope? = null
    @Volatile
    private var active = false
    @Volatile
    private var settingsState = CompanionSettings()
    @Volatile
    private var ready = false
    @Volatile
    private var listenerConnected = false
    private val messageId = AtomicInteger(0)
    private val recent = LinkedHashMap<String, Long>()
    private val recentLock = Any()

    fun start() {
        if (relayScope != null) return
        active = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        relayScope = scope
        scope.launch {
            settings.companion.collectLatest { settingsState = it }
        }
        scope.launch {
            session.status.collectLatest { ready = it.state == WatchSession.State.READY }
        }
    }

    fun stop() {
        active = false
        relayScope?.cancel()
        relayScope = null
        ready = false
        listenerConnected = false
    }

    fun onListenerConnected() {
        listenerConnected = true
    }

    fun onListenerDisconnected() {
        listenerConnected = false
    }

    fun onNotification(sbn: StatusBarNotification) {
        val current = settingsState
        if (!active || !listenerConnected || !ready) return
        if (!current.backgroundEnabled || !current.notificationsEnabled || current.relayPaused) return

        val notification = sbn.notification
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val snapshot = NotificationSnapshot(
            packageName = sbn.packageName,
            title = title,
            text = text,
            category = notification.category,
            flags = notification.flags,
            isClearable = sbn.isClearable,
        )
        if (!NotificationFilter.shouldForward(snapshot, ownPackage, current.allowedPackages, current.otpFilter)) {
            return
        }

        val resolvedTitle = title.ifBlank { appLabel(sbn.packageName) }
        val key = OtpDetector.dedupeKey(sbn.packageName, resolvedTitle, text)
        val window = if (sbn.packageName == defaultSmsPackage()) {
            SMS_DEDUPE_WINDOW_MS
        } else {
            OTHER_DEDUPE_WINDOW_MS
        }
        if (isDuplicate(key, window)) return

        val frame = RawProtocol.notification(
            RawProtocol.WatchMessage(
                id = nextMessageId(),
                type = AppTypeMap.typeFor(sbn.packageName),
                title = resolvedTitle,
                content = text,
                timeMillis = System.currentTimeMillis(),
            ),
        )
        val scope = relayScope ?: return
        scope.launch { session.sendMessage(frame) }
    }

    private fun appLabel(packageName: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun defaultSmsPackage(): String? = runCatching {
        Telephony.Sms.getDefaultSmsPackage(appContext)
    }.getOrNull()

    private fun nextMessageId(): Int =
        messageId.updateAndGet { current -> if (current >= 0xFFFE) 1 else current + 1 }

    private fun isDuplicate(key: String, windowMs: Long): Boolean = synchronized(recentLock) {
        val now = System.currentTimeMillis()
        val oldest = now - OTHER_DEDUPE_WINDOW_MS
        val iterator = recent.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value < oldest) iterator.remove() else break
        }
        val last = recent[key]
        if (last != null && now - last < windowMs) return true
        recent[key] = now
        while (recent.size > MAX_RECENT) {
            val first = recent.entries.iterator()
            if (first.hasNext()) {
                first.next()
                first.remove()
            } else {
                break
            }
        }
        false
    }

    companion object {
        private const val SMS_DEDUPE_WINDOW_MS = 10_000L
        private const val OTHER_DEDUPE_WINDOW_MS = 50_000L
        private const val MAX_RECENT = 64
    }
}
